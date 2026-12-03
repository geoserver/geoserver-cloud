/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */

package org.geoserver.cloud.ogcapi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpStatus.OK;
import static org.springframework.http.MediaType.APPLICATION_JSON;

import java.nio.file.Path;
import org.geoserver.cloud.geoserver.GeoServerApplication;
import org.geoserver.cloud.geoserver.SpringMvcOwnership;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

/**
 * Verifies that the OGC API Features extension and the REST API answer correctly when the WFS and REST configuration
 * services run in the same application context.
 *
 * <p>This is the combination where ownership used to depend on parse order: {@code restconfig} hands Spring MVC to
 * GeoServer's {@code RestConfiguration}, while the OGC API chain reached the same context with a
 * {@code WebMvcConfigurationSupport} subclass of its own. {@code RestConfiguration} owns the infrastructure here, and
 * the OGC API answers over the handler adapter its dispatcher builds from {@code APIConfigurationSupport}.
 */
@SpringBootTest(
        classes = GeoServerApplication.class,
        webEnvironment = WebEnvironment.RANDOM_PORT,
        properties = {"geoserver.services=wfs,restconfig"})
@ActiveProfiles("test")
@AutoConfigureRestTestClient
class OgcApiAndRestConfigCoexistenceTest {

    static @TempDir Path datadir;

    @DynamicPropertySource
    static void setUpDataDir(DynamicPropertyRegistry registry) {
        registry.add("geoserver.backend.data-directory.location", datadir::toAbsolutePath);
        registry.add("gwc.cache-directory", () -> datadir.resolve("gwc").toAbsolutePath());
    }

    @Autowired
    private ConfigurableApplicationContext context;

    @Autowired
    private RestTestClient restClient;

    @BeforeEach
    void authenticateAsAdmin() {
        restClient = restClient
                .mutate()
                .defaultHeaders(headers -> headers.setBasicAuth("admin", "geoserver"))
                .build();
    }

    @Test
    void geoServerRestConfigurationOwnsSpringMvc() {
        SpringMvcOwnership.assertGeoServerRestConfigurationOwnsSpringMvc(context);
    }

    @Test
    void landingPageAnswersJson() {
        OgcApiFeaturesRequests.assertLandingPageAnswersJson(restClient);
    }

    @Test
    void conformanceAnswersJson() {
        OgcApiFeaturesRequests.assertConformanceAnswersJson(restClient);
    }

    @Test
    void restApiKeepsAnsweringJson() {
        EntityExchangeResult<String> response =
                restClient.get().uri("/rest/workspaces").exchange().returnResult(String.class);
        assertThat(response.getStatus()).as("%s", response.getResponseBody()).isEqualTo(OK);
        assertThat(response.getResponseHeaders().getContentType()).isNotNull();
        assertThat(response.getResponseHeaders().getContentType().isCompatibleWith(APPLICATION_JSON))
                .isTrue();
    }
}
