/* (c) 2022 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */

package org.geoserver.cloud.gwc.app;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.http.MediaType.APPLICATION_XML;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.geoserver.catalog.Catalog;
import org.geoserver.catalog.NamespaceInfo;
import org.geoserver.catalog.WorkspaceInfo;
import org.geoserver.catalog.impl.NamespaceInfoImpl;
import org.geoserver.catalog.impl.WorkspaceInfoImpl;
import org.geoserver.cloud.geoserver.GeoServerApplication;
import org.geoserver.cloud.geoserver.SpringMvcOwnership;
import org.geoserver.gwc.GWC;
import org.geoserver.ows.AbstractDispatcherCallback;
import org.geoserver.ows.LocalWorkspace;
import org.geoserver.ows.Request;
import org.geoserver.platform.Service;
import org.geoserver.security.GeoServerSecurityManager;
import org.geoserver.security.GeoServerUserGroupStore;
import org.geoserver.security.validation.PasswordPolicyException;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(
        classes = GeoServerApplication.class,
        webEnvironment = WebEnvironment.RANDOM_PORT,
        properties = {"geoserver.services=gwc"})
@ActiveProfiles("test")
@AutoConfigureTestRestTemplate
@Import(GeoWebCacheApplicationTest.LocalWorkspaceProbe.class)
abstract class GeoWebCacheApplicationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    @Qualifier("rawCatalog")
    private Catalog catalog;

    @Autowired
    private LocalWorkspaceProbe localWorkspace;

    @Autowired
    private GWC gwc;

    @Autowired
    private GeoServerSecurityManager securityManager;

    @Autowired
    private ConfigurableApplicationContext context;

    /**
     * GWC's REST controllers are dispatched by the same Spring MVC infrastructure the GeoServer REST API uses, and GWC
     * pulls in GeoServer's {@code RestConfiguration} for it. Running the gwc service alone must therefore configure
     * Spring MVC the same way as running it alongside {@code restconfig}.
     */
    @Test
    void geoServerRestConfigurationOwnsSpringMvc() {
        SpringMvcOwnership.assertGeoServerRestConfigurationOwnsSpringMvc(context);
    }

    @BeforeEach
    void before() {
        restTemplate = restTemplate.withBasicAuth("admin", "geoserver");
        String rootUri = restTemplate.getRootUri();
        assertThat(rootUri).isNotEmpty();
    }

    @Test
    void testRESTDefaultContentType() {
        ResponseEntity<String> response = testGetRequestContentType("/gwc/rest/layers", APPLICATION_JSON);
        JsonElement parsed = JsonParser.parseString(response.getBody());
        assertThat(parsed.isJsonArray()).isTrue();
    }

    @Test
    void testRESTPathExtensionContentNegotiationJson() {
        ResponseEntity<String> response = testGetRequestContentType("/gwc/rest/layers.json", APPLICATION_JSON);
        JsonElement parsed = JsonParser.parseString(response.getBody());
        assertThat(parsed.isJsonArray()).isTrue();

        testGetRequestContentType("/gwc/rest/layers.xml", APPLICATION_XML);
    }

    @Test
    void testRESTPathExtensionContentNegotiationXml() {
        testGetRequestContentType("/gwc/rest/layers.xml", APPLICATION_XML);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/gwc/rest/layers", "/gwc/rest/layers.json"})
    void deniedRestGetsAccessDeniedPage(String uri) throws IOException, PasswordPolicyException {
        ResponseEntity<String> response = userWithoutAdminRole().getForEntity(uri, String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getBody()).contains("Access Denied");
    }

    /** A client for a user without roles, added to the default user group service on first use. */
    private TestRestTemplate userWithoutAdminRole() throws IOException, PasswordPolicyException {
        GeoServerUserGroupStore store =
                securityManager.loadUserGroupService("default").createStore();
        if (store.getUserByUsername("viewer") == null) {
            store.addUser(store.createUserObject("viewer", "viewer", true));
            store.store();
        }
        return restTemplate.withBasicAuth("viewer", "viewer");
    }

    // the tile layers listed by the capabilities of a workspace depend on the local workspace
    @Test
    void workspaceServiceSetsWorkspace() {
        addWorkspace("wmtsws");
        String uri = "/wmtsws/gwc/service/wmts?service=WMTS&version=1.0.0&request=GetCapabilities";

        ResponseEntity<String> response = restTemplate.getForEntity(uri, String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(localWorkspace.lastWorkspaceName()).isEqualTo("wmtsws");
    }

    // The gwc service has WMS beans to render tiles, without the endpoints to answer WMS requests with them
    @ParameterizedTest
    @ValueSource(strings = {"/ows", "/wms"})
    void wmsEndpointsNotServed(String endpoint) {
        String uri = endpoint + "?service=WMS&version=1.1.1&request=GetMap";

        ResponseEntity<String> response = restTemplate.getForEntity(uri, String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    // GeoWebCache renders a tile by sending a WMS request of its own to the dispatcher
    @Test
    void internalWmsRequestAccepted() throws Exception {
        Map<String, String> getMap = new HashMap<>(Map.of("SERVICE", "WMS", "VERSION", "1.1.1", "REQUEST", "GetMap"));

        org.geowebcache.io.Resource response = gwc.dispatchOwsRequest(getMap, null);

        byte[] content = response.getInputStream().readAllBytes();
        assertThat(new String(content, StandardCharsets.UTF_8)).isNotEmpty().doesNotContain("No service");
    }

    private void addWorkspace(String name) {
        if (null == catalog.getWorkspaceByName(name)) {
            WorkspaceInfo workspace = new WorkspaceInfoImpl();
            workspace.setName(name);
            catalog.add(workspace);
            NamespaceInfo namespace = new NamespaceInfoImpl();
            namespace.setPrefix(name);
            namespace.setURI("http://" + name);
            catalog.add(namespace);
        }
    }

    protected ResponseEntity<String> testGetRequestContentType(String uri, MediaType expected) {
        ResponseEntity<String> response = restTemplate.getForEntity(uri, String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        @Nullable MediaType contentType = response.getHeaders().getContentType();
        assertThat(contentType).isNotNull();
        assertThat(contentType.isCompatibleWith(expected))
                .as("expected %s got %s".formatted(expected, contentType))
                .isTrue();
        return response;
    }

    @Test
    void testPostSeedDoesNotThrowAmbiguousHandlerMapping() {
        String payload =
                """
                <seedRequest>
                  <name>workspace:layer</name>
                  <srs><number>3857</number></srs>
                  <zoomStart>0</zoomStart>
                  <zoomStop>8</zoomStop>
                  <format>image/png</format>
                  <type>reseed</type>
                  <threadCount>2</threadCount>
                </seedRequest>
                """;
        String uri = "/gwc/rest/seed/workspace:layer.xml";

        ResponseEntity<String> response = restTemplate.postForEntity(URI.create(uri), payload, String.class);
        HttpStatusCode statusCode = response.getStatusCode();
        String body = response.getBody();

        // SeedService will throw a 500 error when the layer is not found
        // it's ok we just need to check it doesn't result in an "ambiguous handler mapping" error
        // see org.geoserver.cloud.gwc.config.services.SeedController
        assertThat(statusCode).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(body).contains("Unknown layer workspace:layer");
    }

    /** Records the local workspace of the GWC service requests handled by GeoServer's dispatcher. */
    static class LocalWorkspaceProbe extends AbstractDispatcherCallback {

        private final AtomicReference<String> lastWorkspaceName = new AtomicReference<>();

        @Override
        public Service serviceDispatched(Request request, Service service) {
            WorkspaceInfo workspace = LocalWorkspace.get();
            lastWorkspaceName.set(null == workspace ? null : workspace.getName());
            return service;
        }

        @Nullable
        String lastWorkspaceName() {
            return lastWorkspaceName.get();
        }
    }
}
