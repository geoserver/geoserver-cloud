/* (c) 2020 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */

package org.geoserver.cloud.wps;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.Map;
import org.geoserver.cloud.autoconfigure.extensions.test.ConditionalTestAutoConfiguration;
import org.geoserver.cloud.geoserver.GeoServerApplication;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.xmlunit.assertj3.XmlAssert;

@SpringBootTest(
        classes = GeoServerApplication.class,
        webEnvironment = WebEnvironment.RANDOM_PORT,
        properties = {"geoserver.services=wps"})
@ActiveProfiles("test")
@AutoConfigureRestTestClient
class WpsApplicationTest {

    static @TempDir Path datadir;

    private @Autowired ConfigurableApplicationContext context;

    @DynamicPropertySource
    static void setUpDataDir(DynamicPropertyRegistry registry) {
        Path gwcdir = datadir.resolve("gwc");
        registry.add("geoserver.backend.data-directory.location", datadir::toAbsolutePath);
        registry.add("gwc.cache-directory", gwcdir::toAbsolutePath);
    }

    private RestTestClient restClient = RestTestClient.bindToServer()
            .defaultHeaders(headers -> headers.setBasicAuth("admin", "geoserver"))
            .build();

    @Test
    void owsGetCapabilitiesSmokeTest(@LocalServerPort int servicePort) {
        String url = "http://localhost:%d/ows?SERVICE=WPS&REQUEST=GETCAPABILITIES&VERSION=1.0.0".formatted(servicePort);
        String caps = getResponseBody(url);
        Map<String, String> nscontext = Map.of("wps", "http://www.opengis.net/wps/1.0.0");
        XmlAssert.assertThat(caps).withNamespaceContext(nscontext).hasXPath("/wps:Capabilities");
    }

    @Test
    void wpsGetCapabilitiesSmokeTest(@LocalServerPort int servicePort) {
        String url = "http://localhost:%d/wps?SERVICE=WPS&REQUEST=GETCAPABILITIES&VERSION=1.0.0".formatted(servicePort);
        String caps = getResponseBody(url);
        Map<String, String> nscontext = Map.of("wps", "http://www.opengis.net/wps/1.0.0");
        XmlAssert.assertThat(caps).withNamespaceContext(nscontext).hasXPath("/wps:Capabilities");
    }

    // WPS needs the WCS beans, and does not answer WCS requests with them
    @Test
    void wcsRequestRejected(@LocalServerPort int servicePort) {
        String url = "http://localhost:%d/ows?SERVICE=WCS&REQUEST=GetCapabilities".formatted(servicePort);

        String response = getResponseBody(url);

        assertThat(response).contains("ExceptionReport").contains("No service: ( WCS )");
    }

    // WPS needs the WCS and WFS beans, without their endpoints
    @ParameterizedTest
    @ValueSource(strings = {"wcs", "wfs"})
    void otherEndpointsNotServed(String endpoint, @LocalServerPort int servicePort) {
        String url = "http://localhost:%d/%s?REQUEST=GetCapabilities".formatted(servicePort, endpoint);

        EntityExchangeResult<String> response =
                restClient.get().uri(url).exchange().returnResult(String.class);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    private String getResponseBody(String url) {
        return restClient.get().uri(url).exchange().returnResult(String.class).getResponseBody();
    }

    /**
     * Tests the service-specific conditional annotations.
     *
     * <p>Verifies that only the WPS conditional bean is activated in this service, based on the
     * geoserver.service.wps.enabled=true property set in bootstrap.yml. This test relies on the
     * ConditionalTestAutoConfiguration class from the extensions-core test-jar, which contains beans conditionally
     * activated based on each GeoServer service type.
     */
    @Test
    void testServiceConditionalAnnotations() {
        // This should exist in WPS service
        assertThat(context.containsBean("wpsConditionalBean")).isTrue();

        ConditionalTestAutoConfiguration.ConditionalTestBean bean =
                context.getBean("wpsConditionalBean", ConditionalTestAutoConfiguration.ConditionalTestBean.class);
        assertThat(bean.getServiceName()).isEqualTo("WPS");

        // These should not exist in WPS service
        assertThat(context.containsBean("wfsConditionalBean")).isFalse();
        assertThat(context.containsBean("wcsConditionalBean")).isFalse();
        assertThat(context.containsBean("wmsConditionalBean")).isFalse();
        assertThat(context.containsBean("restConditionalBean")).isFalse();
        assertThat(context.containsBean("webUiConditionalBean")).isFalse();
    }
}
