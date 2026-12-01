/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.cloud.gateway.filter;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.server.mvc.filter.FormFilter;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/** @since 3.0.3 */
class OwsBodyServiceFilterTest {

    private static final String WFS_REQUEST =
            "<wfs:GetCapabilities service=\"WFS\" xmlns:wfs=\"http://www.opengis.net/wfs\"/>";

    private final OwsBodyServiceFilter filter = new OwsBodyServiceFilter();

    // FormFilter hides the form fields from the filters after it, and has parsed them by then
    @Test
    void runsAfterFormFilter() {
        FormFilter formFilter = new FormFilter();

        assertThat(filter.getOrder()).isGreaterThan(formFilter.getOrder());
    }

    @Test
    void xmlBody() throws ServletException, IOException {
        HttpServletRequest filtered = filter(xmlPost("/geoserver/cloud/ows", WFS_REQUEST));

        assertThat(bodyService(filtered)).isEqualTo("WFS");
        assertThat(body(filtered)).isEqualTo(WFS_REQUEST);
    }

    @Test
    void xmlBody_workspacePath() throws ServletException, IOException {
        HttpServletRequest filtered = filter(xmlPost("/geoserver/cloud/topp/states/ows", WFS_REQUEST));

        assertThat(bodyService(filtered)).isEqualTo("WFS");
    }

    // Only the start of the body is read to find the service, and the whole body reaches the service
    @Test
    void xmlBody_largerThanPeek() throws ServletException, IOException {
        String inputs = "<wps:Input/>".repeat(OwsBodyServiceFilter.PEEK_SIZE);
        String request = "<wps:Execute service=\"WPS\" xmlns:wps=\"http://www.opengis.net/wps/1.0.0\">" + inputs
                + "</wps:Execute>";

        HttpServletRequest filtered = filter(xmlPost("/ows", request));

        assertThat(bodyService(filtered)).isEqualTo("WPS");
        assertThat(body(filtered)).isEqualTo(request);
    }

    @Test
    void xmlBody_utf16() throws ServletException, IOException {
        String request = "<?xml version=\"1.0\" encoding=\"UTF-16\"?>" + WFS_REQUEST;
        MockHttpServletRequest post = new MockHttpServletRequest("POST", "/ows");
        post.setContentType("application/xml");
        post.setContent(request.getBytes(StandardCharsets.UTF_16));

        HttpServletRequest filtered = filter(post);

        assertThat(bodyService(filtered)).isEqualTo("WFS");
    }

    @Test
    void soapBody() throws ServletException, IOException {
        String request = "<soap:Envelope xmlns:soap=\"http://www.w3.org/2003/05/soap-envelope\">"
                + "<soap:Header><t:Trace xmlns:t=\"urn:test\" service=\"none\"/></soap:Header>"
                + "<soap:Body><wfs:GetFeature service=\"WFS\" xmlns:wfs=\"http://www.opengis.net/wfs/2.0\"/></soap:Body>"
                + "</soap:Envelope>";

        HttpServletRequest filtered = filter(xmlPost("/ows", request));

        assertThat(bodyService(filtered)).isEqualTo("WFS");
        assertThat(body(filtered)).isEqualTo(request);
    }

    @Test
    void xmlBody_noServiceAttribute() throws ServletException, IOException {
        String request = "<GetCapabilities/>";

        HttpServletRequest filtered = filter(xmlPost("/ows", request));

        assertThat(bodyService(filtered)).isNull();
        assertThat(body(filtered)).isEqualTo(request);
    }

    @Test
    void bodyNotXml() throws ServletException, IOException {
        String request = "service=WFS, but not in a form";

        HttpServletRequest filtered = filter(xmlPost("/ows", request));

        assertThat(bodyService(filtered)).isNull();
        assertThat(body(filtered)).isEqualTo(request);
    }

    @Test
    void emptyBody() throws ServletException, IOException {
        HttpServletRequest filtered = filter(xmlPost("/ows", ""));

        assertThat(bodyService(filtered)).isNull();
        assertThat(filtered.getInputStream().isFinished()).isTrue();
    }

    // The servlet container holds the form fields as request parameters
    @Test
    void formBody() throws ServletException, IOException {
        MockHttpServletRequest post = new MockHttpServletRequest("POST", "/geoserver/cloud/ows");
        post.setContentType("application/x-www-form-urlencoded");
        post.addParameter("request", "GetCapabilities");
        post.addParameter("SERVICE", "wfs");

        HttpServletRequest filtered = filter(post);

        assertThat(bodyService(filtered)).isEqualTo("wfs");
    }

    // The query string decides when it names a service: the body is not read
    @Test
    void queryStringService() throws ServletException, IOException {
        MockHttpServletRequest post = xmlPost("/ows", WFS_REQUEST);
        post.setQueryString("request=GetCapabilities&SERVICE=WMS");

        HttpServletRequest filtered = filter(post);

        assertThat(filtered).isSameAs(post);
        assertThat(bodyService(filtered)).isNull();
    }

    @Test
    void getRequest() throws ServletException, IOException {
        MockHttpServletRequest get = new MockHttpServletRequest("GET", "/ows");
        get.setQueryString("request=GetCapabilities");

        HttpServletRequest filtered = filter(get);

        assertThat(filtered).isSameAs(get);
        assertThat(bodyService(filtered)).isNull();
    }

    @Test
    void otherPath() throws ServletException, IOException {
        MockHttpServletRequest post = xmlPost("/geoserver/cloud/wfs", WFS_REQUEST);

        HttpServletRequest filtered = filter(post);

        assertThat(filtered).isSameAs(post);
        assertThat(bodyService(filtered)).isNull();
    }

    /** Runs the filter and returns the request it passed down the chain. */
    private HttpServletRequest filter(MockHttpServletRequest request) throws ServletException, IOException {
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request, new MockHttpServletResponse(), chain);
        return (HttpServletRequest) chain.getRequest();
    }

    private static String bodyService(HttpServletRequest request) {
        return (String) request.getAttribute(OwsBodyServiceFilter.SERVICE_ATTRIBUTE);
    }

    private static String body(HttpServletRequest request) throws IOException {
        byte[] content = request.getInputStream().readAllBytes();
        return new String(content, StandardCharsets.UTF_8);
    }

    private static MockHttpServletRequest xmlPost(String path, String body) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
        request.setContentType("application/xml");
        request.setContent(body.getBytes(StandardCharsets.UTF_8));
        return request;
    }
}
