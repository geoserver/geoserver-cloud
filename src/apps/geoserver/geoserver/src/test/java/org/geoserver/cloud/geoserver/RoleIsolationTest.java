/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.cloud.geoserver;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.geoserver.wms.WMS;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * Boots a handful of role combinations to verify {@code geoserver.services} keeps unselected services out of the
 * context, rather than exercising every possible combination: the wms-only and webui-only roles cover the two isolation
 * directions that matter most, and the stateless-services composite covers running several non-webui services side by
 * side.
 *
 * <p>The web UI's admin pages for the wms, wfs, wcs and wps services (see {@code WebWmsAutoConfiguration} and its
 * siblings) each import that service's full core configuration to power their settings pages, independently of whether
 * the corresponding OWS service is in {@code geoserver.services}. A webui-only role has the beans of those four
 * services without their endpoints, and rejects the requests for OGC API Features, loaded for the link of the home
 * page; the REST API and the GWC endpoints, which have no such admin-page shortcut, are absent.
 */
class RoleIsolationTest {

    abstract static class WithDataDir {

        static @TempDir Path datadir;

        @DynamicPropertySource
        static void setUpDataDir(DynamicPropertyRegistry registry) {
            registry.add("geoserver.backend.data-directory.location", datadir::toAbsolutePath);
            registry.add("gwc.cache-directory", () -> datadir.resolve("gwc").toAbsolutePath());
        }
    }

    @Nested
    @SpringBootTest(classes = GeoServerApplication.class, properties = "geoserver.services=wms")
    @ActiveProfiles("test")
    class WmsRole extends WithDataDir {

        @Autowired
        ApplicationContext context;

        @Test
        void noWebUiNoRest() {
            assertThat(context.getBeansOfType(org.geoserver.web.GeoServerApplication.class))
                    .isEmpty();
            assertThat(context.containsBean("restRequestPathInfoFilter")).isFalse();
            assertThat(context.getBeansOfType(WMS.class)).isNotEmpty();
        }

        // The ows endpoint of an application running an OWS service answers the service exception for the others
        @Test
        void otherOwsServiceRejected() throws Exception {
            MockHttpServletRequestBuilder getCapabilities =
                    MockMvcRequestBuilders.get("/ows").param("service", "WFS").param("request", "GetCapabilities");

            MvcResult result = mockMvc(context).perform(getCapabilities).andReturn();

            String response = result.getResponse().getContentAsString();
            assertThat(response).contains("No service: ( WFS )");
        }

        // WMS has GeoWebCache to serve tiled requests, and does not answer at the GeoWebCache endpoints
        @ParameterizedTest
        @ValueSource(strings = {"/gwc/service/wmts", "/gwc/rest/layers.json", "/wfs"})
        void otherEndpointsNotServed(String path) throws Exception {
            assertNotFound(context, path);
        }
    }

    @Nested
    @SpringBootTest(classes = GeoServerApplication.class, properties = "geoserver.services=webui")
    @ActiveProfiles("test")
    class WebUiRole extends WithDataDir {

        @Autowired
        ApplicationContext context;

        /**
         * The REST API and GWC, unlike wms/wfs/wcs/wps (see the class javadoc), have no web-ui admin-page shortcut that
         * pulls them in outside {@code geoserver.services}; a webui-only role must leave both off.
         */
        @Test
        void noRestNoGwcDispatch() {
            assertThat(context.getBeansOfType(org.geoserver.web.GeoServerApplication.class))
                    .isNotEmpty();
            assertThat(context.containsBean("restRequestPathInfoFilter")).isFalse();
            assertThat(context.containsBean("gwcDispatcherController")).isFalse();
        }

        // The web UI has the beans of the OWS services and of GeoWebCache for its pages, without their endpoints
        @ParameterizedTest
        @ValueSource(strings = {"/ows", "/wms", "/wfs", "/wcs", "/wps", "/gwc/service/wmts", "/gwc/rest/layers.json"})
        void serviceEndpointsNotServed(String path) throws Exception {
            assertNotFound(context, path);
        }

        // The web UI has the OGC API Features service for the link of its home page, and does not answer its requests
        @ParameterizedTest
        @ValueSource(strings = {"/ogc/features/v1", "/ogc/features/v1/collections"})
        void ogcApiRequestsRejected(String path) throws Exception {
            assertNotFound(context, path);
        }
    }

    @Nested
    @SpringBootTest(
            classes = GeoServerApplication.class,
            properties = "geoserver.services=wms,wfs,wcs,wps,gwc,restconfig")
    @ActiveProfiles("test")
    class ServicesRole extends WithDataDir {

        @Autowired
        ApplicationContext context;

        @Test
        void statelessServicesWithoutWebUi() {
            assertThat(context.getBeansOfType(org.geoserver.web.GeoServerApplication.class))
                    .isEmpty();
            assertThat(context.getBeansOfType(WMS.class)).isNotEmpty();
            assertThat(context.containsBean("restRequestPathInfoFilter")).isTrue();
        }
    }

    private static void assertNotFound(ApplicationContext context, String path) throws Exception {
        MockHttpServletRequestBuilder getCapabilities =
                MockMvcRequestBuilders.get(path).param("request", "GetCapabilities");

        MvcResult result = mockMvc(context).perform(getCapabilities).andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(404);
    }

    private static MockMvc mockMvc(ApplicationContext context) {
        return MockMvcBuilders.webAppContextSetup((WebApplicationContext) context)
                .build();
    }
}
