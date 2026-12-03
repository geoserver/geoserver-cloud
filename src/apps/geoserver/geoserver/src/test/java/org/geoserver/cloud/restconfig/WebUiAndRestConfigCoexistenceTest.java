/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */

package org.geoserver.cloud.restconfig;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpStatus.OK;
import static org.springframework.http.MediaType.TEXT_HTML;

import java.nio.file.Path;
import org.geoserver.cloud.geoserver.GeoServerApplication;
import org.geoserver.cloud.geoserver.SpringMvcOwnership;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

/**
 * Verifies that the Wicket web UI keeps answering correctly when it runs alongside the REST configuration service in
 * the same application context.
 *
 * <p>Enabling {@code restconfig} hands Spring MVC over to GeoServer's {@code RestConfiguration}, which replaces the
 * handler mapping and Spring Boot's default static-resource handlers (for {@code classpath:/static},
 * {@code classpath:/META-INF/resources} and webjars) for the whole context. The web UI does not depend on those: Wicket
 * serves its pages and resources through its own servlet filter, mounted at {@code /web/*} independently of which
 * {@code WebMvcConfigurationSupport} owns Spring MVC.
 */
@SpringBootTest(
        classes = GeoServerApplication.class,
        webEnvironment = WebEnvironment.RANDOM_PORT,
        properties = {"geoserver.services=webui,restconfig"})
@ActiveProfiles("test")
@AutoConfigureRestTestClient
class WebUiAndRestConfigCoexistenceTest {

    static @TempDir Path datadir;

    @DynamicPropertySource
    static void setUpDataDir(DynamicPropertyRegistry registry) {
        registry.add("geoserver.backend.data-directory.location", datadir::toAbsolutePath);
        registry.add("gwc.cache-directory", () -> datadir.resolve("gwc").toAbsolutePath());
    }

    @Autowired
    private RestTestClient restClient;

    @Autowired
    private ConfigurableApplicationContext context;

    @Test
    void geoServerRestConfigurationOwnsSpringMvc() {
        SpringMvcOwnership.assertGeoServerRestConfigurationOwnsSpringMvc(context);
    }

    @Test
    void wicketPageRenders() {
        EntityExchangeResult<String> response = assertContentType("/web/", TEXT_HTML);
        assertThat(response.getResponseBody()).contains("GeoServer");
    }

    /**
     * The {@code geoserver-cloud.css} theme is contributed through a Wicket {@code HeaderContribution} scoped to
     * {@code GeoServerBasePage}, and served at Wicket's package-resource URL, independently of Spring Boot's own
     * static-resource handlers.
     */
    @Test
    void wicketPackageResourceIsServed() {
        MediaType textCss = MediaType.valueOf("text/css");
        EntityExchangeResult<String> response = assertContentType(
                "/web/wicket/resource/org.geoserver.web.GeoServerBasePage/geoserver-cloud.css", textCss);
        assertThat(response.getResponseBody()).contains(".unused");
    }

    private EntityExchangeResult<String> assertContentType(String uri, MediaType expected) {
        EntityExchangeResult<String> response =
                restClient.get().uri(uri).exchange().returnResult(String.class);
        assertThat(response.getStatus())
                .as("%s -> %s", uri, response.getResponseBody())
                .isEqualTo(OK);
        MediaType contentType = response.getResponseHeaders().getContentType();
        assertThat(contentType).isNotNull();
        assertThat(contentType.isCompatibleWith(expected))
                .as("%s: expected %s got %s", uri, expected, contentType)
                .isTrue();
        return response;
    }
}
