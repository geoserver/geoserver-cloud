/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.cloud.gateway.filter;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.util.List;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.ByteArrayHttpMessageConverter;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.function.HandlerFilterFunction;
import org.springframework.web.servlet.function.ServerRequest;
import org.springframework.web.servlet.function.ServerResponse;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

/** @since 3.0.3 */
class OwsNoServiceTest {

    private static final String OWS_NAMESPACE = "http://www.opengis.net/ows";

    private final MockHttpServletRequest request = new MockHttpServletRequest("GET", "/ows");

    @Test
    void noService() throws Exception {
        MockHttpServletResponse response = answer();

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentType()).isEqualTo("application/xml");
        Element exception = exception(response);
        assertThat(exception.getAttribute("exceptionCode")).isEqualTo("InvalidParameterValue");
        assertThat(exception.getAttribute("locator")).isEqualTo("service");
        assertThat(exception.getTextContent().strip()).isEqualTo("No service: ( OWS )");
    }

    @Test
    void unknownService() throws Exception {
        request.setParameter("SERVICE", "CSW");

        MockHttpServletResponse response = answer();

        assertThat(exception(response).getTextContent().strip()).isEqualTo("No service: ( CSW )");
    }

    @Test
    void blankService() throws Exception {
        request.setParameter("service", " ");

        MockHttpServletResponse response = answer();

        assertThat(exception(response).getTextContent().strip()).isEqualTo("No service: ( OWS )");
    }

    // OwsBodyServiceFilter finds the service named in the body of a POST request
    @Test
    void bodyService() throws Exception {
        request.setMethod("POST");
        request.setAttribute(OwsBodyServiceFilter.SERVICE_ATTRIBUTE, "CSW");

        MockHttpServletResponse response = answer();

        assertThat(exception(response).getTextContent().strip()).isEqualTo("No service: ( CSW )");
    }

    // The service comes from the client: the report stays a well formed document
    @Test
    void serviceIsEscaped() throws Exception {
        request.setParameter("service", "<a&b>");

        MockHttpServletResponse response = answer();

        assertThat(exception(response).getTextContent().strip()).isEqualTo("No service: ( <a&b> )");
    }

    private MockHttpServletResponse answer() throws Exception {
        HandlerFilterFunction<ServerResponse, ServerResponse> filter = GeoServerGatewayFilterFunctions.owsNoService();
        ServerRequest serverRequest = ServerRequest.create(request, List.of());

        ServerResponse response = filter.filter(serverRequest, _ -> {
            throw new AssertionError("the request must not be forwarded");
        });

        MockHttpServletResponse servletResponse = new MockHttpServletResponse();
        List<HttpMessageConverter<?>> converters = List.of(new ByteArrayHttpMessageConverter());
        response.writeTo(request, servletResponse, () -> converters);
        return servletResponse;
    }

    private static Element exception(MockHttpServletResponse response) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        ByteArrayInputStream body = new ByteArrayInputStream(response.getContentAsByteArray());
        Document report = factory.newDocumentBuilder().parse(body);
        assertThat(report.getDocumentElement().getLocalName()).isEqualTo("ExceptionReport");
        assertThat(report.getDocumentElement().getNamespaceURI()).isEqualTo(OWS_NAMESPACE);
        return (Element)
                report.getElementsByTagNameNS(OWS_NAMESPACE, "Exception").item(0);
    }
}
