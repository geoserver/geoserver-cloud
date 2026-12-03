/* (c) 2020 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */

package org.geoserver.cloud.restconfig;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.list;
import static org.assertj.core.api.InstanceOfAssertFactories.type;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.http.HttpStatus.CREATED;
import static org.springframework.http.HttpStatus.FORBIDDEN;
import static org.springframework.http.HttpStatus.NOT_FOUND;
import static org.springframework.http.HttpStatus.OK;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.http.MediaType.APPLICATION_XML;
import static org.springframework.http.MediaType.TEXT_HTML;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.geoserver.catalog.Catalog;
import org.geoserver.catalog.CatalogFactory;
import org.geoserver.catalog.DataStoreInfo;
import org.geoserver.catalog.FeatureTypeInfo;
import org.geoserver.catalog.LayerInfo;
import org.geoserver.catalog.NamespaceInfo;
import org.geoserver.catalog.ProjectionPolicy;
import org.geoserver.catalog.SLDHandler;
import org.geoserver.catalog.StyleInfo;
import org.geoserver.catalog.Styles;
import org.geoserver.catalog.WorkspaceInfo;
import org.geoserver.cloud.autoconfigure.extensions.test.ConditionalTestAutoConfiguration;
import org.geoserver.cloud.geoserver.GeoServerApplication;
import org.geoserver.cloud.geoserver.SpringMvcOwnership;
import org.geoserver.config.GeoServer;
import org.geoserver.config.util.XStreamPersisterInitializer;
import org.geoserver.gwc.GWC;
import org.geoserver.gwc.layer.TileLayerCatalog;
import org.geoserver.inspire.InspireXStreamPersisterInitializer;
import org.geoserver.ogcapi.FilterConformanceXStreamPersisterInitializer;
import org.geoserver.ogcapi.LinkInfo;
import org.geoserver.ogcapi.OGCAPIXStreamPersisterInitializer;
import org.geoserver.ogcapi.impl.LinkInfoImpl;
import org.geoserver.ogcapi.v1.features.FeatureConformance;
import org.geoserver.ogcapi.v1.features.FeatureServiceXStreamPersisterInitializer;
import org.geoserver.wfs.WFSInfo;
import org.geoserver.wfs.WFSXStreamPersisterInitializer;
import org.geotools.api.style.Style;
import org.geotools.data.wfs.internal.v2_0.storedquery.StoredQueryConfiguration;
import org.geotools.geometry.jts.ReferencedEnvelope;
import org.geotools.referencing.crs.DefaultGeographicCRS;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.ExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

@AutoConfigureRestTestClient
@SpringBootTest(
        classes = GeoServerApplication.class,
        webEnvironment = WebEnvironment.RANDOM_PORT,
        properties = {
            "geoserver.services=restconfig",
            // exercised by the gateway shared authentication tests below; the combined app
            // turns this off by default since it trusts x-gsc-* request headers, which is only
            // safe behind a gateway
            "geoserver.extension.security.gateway-shared-auth.enabled=true",
            "geoserver.extension.security.gateway-shared-auth.auto=true"
        })
abstract class RestConfigApplicationTest {

    @Autowired
    private RestTestClient restClient;

    @Autowired
    protected ConfigurableApplicationContext context;

    protected @Autowired Catalog catalog;

    protected @Autowired GeoServer geoServer;

    @Test
    void gwcCoreIntegrationPresent() {
        assertThat(context.containsBean("gwcFacade"))
                .as("the GWC mediator bean must exist for tile layers to follow catalog changes (issue #519)")
                .isTrue();
        assertThat(context.containsBean("gwcCatalogConfiguration")).isTrue();
    }

    // The REST API has GeoWebCache for the tile layers to follow the catalog, without the GeoWebCache endpoints
    @ParameterizedTest
    @ValueSource(strings = {"/gwc/rest/layers.json", "/gwc/service/wmts?request=GetCapabilities"})
    void gwcEndpointsNotServed(String uri) {
        authenticateAsAdmin();

        EntityExchangeResult<String> response =
                restClient.get().uri(uri).exchange().returnResult(String.class);

        assertThat(response.getStatus()).isEqualTo(NOT_FOUND);
    }

    private void authenticateAsAdmin() {
        restClient = restClient
                .mutate()
                .defaultHeaders(headers -> headers.setBasicAuth("admin", "geoserver"))
                .build();
    }

    @Test
    void tileLayerFollowsCatalogLifecycle(@TempDir Path storeDirectory) throws IOException {
        GWC gwc = context.getBean("gwcFacade", GWC.class);
        assertThat(gwc.getConfig().isCacheLayersByDefault()).isTrue();

        try {
            LayerInfo layer = createVectorLayer(storeDirectory, "gwclifecycle", "gwclifecyclestore", "roads");

            assertThat(gwc.tileLayerExists("gwclifecycle:roads"))
                    .as("adding a layer must create its tile layer")
                    .isTrue();

            FeatureTypeInfo toRename = catalog.getFeatureTypeByName("gwclifecycle", "roads");
            toRename.setName("streets");
            catalog.save(toRename);

            assertThat(gwc.tileLayerExists("gwclifecycle:streets"))
                    .as("renaming the resource must rename the tile layer")
                    .isTrue();
            assertThat(gwc.tileLayerExists("gwclifecycle:roads")).isFalse();

            catalog.remove(catalog.getLayer(layer.getId()));
            catalog.remove(catalog.getFeatureTypeByName("gwclifecycle", "streets"));

            assertThat(gwc.tileLayerExists("gwclifecycle:streets"))
                    .as("removing the layer must remove its tile layer")
                    .isFalse();
        } finally {
            dropVectorLayerTree("gwclifecycle", "gwclifecyclestore", "streets", "roads");
        }
    }

    /**
     * A tile layer looked up by name resolves its {@code PublishedInfo} and keeps it, which leaves the tile layer
     * resolvable even once its layer is gone. This test never looks one up, and checks the tile layer storage instead
     * of the configuration that hid it, which makes a removal that leaves the stored configuration behind fail here.
     */
    @Test
    void removingALayerRemovesItsStoredTileLayerConfiguration(@TempDir Path storeDirectory) throws IOException {
        TileLayerCatalog tileLayerCatalog =
                context.getBeanProvider(TileLayerCatalog.class).getIfAvailable();
        assumeTrue(tileLayerCatalog != null, "backend keeps tile layer configurations outside a TileLayerCatalog");

        try {
            LayerInfo layer = createVectorLayer(storeDirectory, "gwccoldcache", "gwccoldcachestore", "roads");
            assertThat(tileLayerCatalog.getLayerById(layer.getId())).isNotNull();

            catalog.remove(catalog.getLayer(layer.getId()));

            assertThat(tileLayerCatalog.getLayerById(layer.getId()))
                    .as("the stored tile layer configuration must be gone, not just hidden")
                    .isNull();
        } finally {
            dropVectorLayerTree("gwccoldcache", "gwccoldcachestore", "roads");
        }
    }

    @Test
    void tileLayerFollowsWorkspaceRename(@TempDir Path storeDirectory) throws IOException {
        GWC gwc = context.getBean("gwcFacade", GWC.class);

        try {
            createVectorLayer(storeDirectory, "gwcwsrename", "gwcwsrenamestore", "roads");
            assertThat(gwc.tileLayerExists("gwcwsrename:roads")).isTrue();

            WorkspaceInfo ws = catalog.getWorkspaceByName("gwcwsrename");
            ws.setName("gwcwsrenamed");
            catalog.save(ws);
            NamespaceInfo ns = catalog.getNamespaceByPrefix("gwcwsrename");
            if (ns != null) {
                ns.setPrefix("gwcwsrenamed");
                catalog.save(ns);
            }

            assertThat(gwc.tileLayerExists("gwcwsrenamed:roads"))
                    .as("renaming the workspace must rename its tile layers")
                    .isTrue();
            assertThat(gwc.tileLayerExists("gwcwsrename:roads")).isFalse();
        } finally {
            dropVectorLayerTree("gwcwsrenamed", "gwcwsrenamestore", "roads");
            dropVectorLayerTree("gwcwsrename", "gwcwsrenamestore", "roads");
        }
    }

    @Test
    void tileLayerFollowsStoreMoveToAnotherWorkspace(@TempDir Path storeDirectory) throws IOException {
        GWC gwc = context.getBean("gwcFacade", GWC.class);

        try {
            createVectorLayer(storeDirectory, "gwcmovesource", "gwcmovestore", "roads");
            assertThat(gwc.tileLayerExists("gwcmovesource:roads")).isTrue();

            WorkspaceInfo targetWs = catalog.getFactory().createWorkspace();
            targetWs.setName("gwcmovetarget");
            NamespaceInfo targetNs = catalog.getFactory().createNamespace();
            targetNs.setPrefix("gwcmovetarget");
            targetNs.setURI("http://gwcmovetarget.test");
            catalog.add(targetWs);
            catalog.add(targetNs);

            DataStoreInfo store = catalog.getDataStoreByName("gwcmovesource", "gwcmovestore");
            store.setWorkspace(catalog.getWorkspaceByName("gwcmovetarget"));
            catalog.save(store);

            assertThat(gwc.tileLayerExists("gwcmovetarget:roads"))
                    .as("relocating the store must rename the tile layers of its layers")
                    .isTrue();
            assertThat(gwc.tileLayerExists("gwcmovesource:roads")).isFalse();
        } finally {
            dropVectorLayerTree("gwcmovetarget", "gwcmovestore", "roads");
            dropVectorLayerTree("gwcmovesource", "gwcmovestore", "roads");
        }
    }

    /**
     * Creates a workspace, namespace, property-file datastore, feature type, and layer, returning the layer. The
     * datastore is backed by a real property file to make the layer loadable, as required for automatic tile layer
     * creation.
     */
    private LayerInfo createVectorLayer(Path storeDirectory, String wsName, String storeName, String ftName)
            throws IOException {
        Files.writeString(
                storeDirectory.resolve(ftName + ".properties"),
                """
                _=geom:Point:srid=4326,name:String
                %s.1=POINT(1 1)|first street
                """
                        .formatted(ftName));

        CatalogFactory factory = catalog.getFactory();
        WorkspaceInfo ws = factory.createWorkspace();
        ws.setName(wsName);
        NamespaceInfo ns = factory.createNamespace();
        ns.setPrefix(wsName);
        ns.setURI("http://%s.test".formatted(wsName));
        catalog.add(ws);
        catalog.add(ns);

        DataStoreInfo store = factory.createDataStore();
        store.setWorkspace(catalog.getWorkspace(ws.getId()));
        store.setName(storeName);
        store.setEnabled(true);
        store.getConnectionParameters().put("directory", storeDirectory.toFile().getAbsolutePath());
        store.getConnectionParameters().put("namespace", ns.getURI());
        catalog.add(store);

        FeatureTypeInfo ft = factory.createFeatureType();
        ft.setStore(catalog.getDataStore(store.getId()));
        ft.setNamespace(catalog.getNamespace(ns.getId()));
        ft.setName(ftName);
        ft.setNativeName(ftName);
        ft.setSRS("EPSG:4326");
        ft.setProjectionPolicy(ProjectionPolicy.NONE);
        ReferencedEnvelope world = new ReferencedEnvelope(-180, 180, -90, 90, DefaultGeographicCRS.WGS84);
        ft.setNativeBoundingBox(world);
        ft.setLatLonBoundingBox(world);
        ft.setEnabled(true);
        catalog.add(ft);

        LayerInfo layer = factory.createLayer();
        layer.setResource(catalog.getFeatureType(ft.getId()));
        catalog.add(layer);
        return catalog.getLayer(layer.getId());
    }

    /** Best-effort removal of the whole tree created by {@link #createVectorLayer}, never masking test outcomes. */
    private void dropVectorLayerTree(String wsName, String storeName, String... ftNames) {
        for (String ftName : ftNames) {
            removeQuietly(() -> catalog.getLayerByName(wsName + ":" + ftName), catalog::remove);
            removeQuietly(() -> catalog.getFeatureTypeByName(wsName, ftName), catalog::remove);
        }
        removeQuietly(() -> catalog.getDataStoreByName(wsName, storeName), catalog::remove);
        removeQuietly(() -> catalog.getNamespaceByPrefix(wsName), catalog::remove);
        removeQuietly(() -> catalog.getWorkspaceByName(wsName), catalog::remove);
    }

    /** Best-effort cleanup that never masks the test outcome. */
    private <T> void removeQuietly(Supplier<T> finder, Consumer<T> remover) {
        try {
            T found = finder.get();
            if (found != null) {
                remover.accept(found);
            }
        } catch (RuntimeException _) {
            // ignore, the assertion failure is the interesting outcome
        }
    }

    @Test
    void geoServerRestConfigurationOwnsSpringMvc() {
        SpringMvcOwnership.assertGeoServerRestConfigurationOwnsSpringMvc(context);
    }

    @Test
    void testAnnonymousForbidden() {
        EntityExchangeResult<String> response =
                restClient.get().uri("/rest").exchange().returnResult(String.class);
        assertThat(response.getStatus()).isEqualTo(FORBIDDEN);
    }

    @Test
    void testGatewaySharedAuthenticationForbidden() {
        EntityExchangeResult<String> response = restClient
                .get()
                .uri("/rest")
                .header("x-gsc-username", "gabe")
                .header("x-gsc-roles", "ROLE_USER")
                .exchange()
                .returnResult(String.class);

        assertThat(response.getStatus()).isEqualTo(FORBIDDEN);
        assertThat(response.getResponseBody())
                .as("the access denied page must be served whether the classpath holds it exploded or in a jar")
                .contains("Access Denied");
    }

    @Test
    void testGatewaySharedAuthenticationAdmin() {
        EntityExchangeResult<String> response = restClient
                .get()
                .uri("/rest")
                .header("x-gsc-username", "gabe")
                .header("x-gsc-roles", "ADMIN")
                .exchange()
                .returnResult(String.class);
        assertThat(response.getStatus()).isEqualTo(OK);
    }

    // The admin login of the default user service holds ADMIN, mapped by GeoServer to ROLE_ADMINISTRATOR
    @Test
    void adminIncrementsUpdateSequence() {
        authenticateAsAdmin();
        EntityExchangeResult<String> response =
                restClient.post().uri("/admin/updatesequence").exchange().returnResult(String.class);
        assertThat(response.getStatus()).isEqualTo(OK);
        assertThat(response.getResponseBody()).contains("\"observed\"", "\"real\"");
    }

    // The denied POST is forwarded to the access denied page, which must keep the 403
    @Test
    void userCannotIncrementUpdateSequence() {
        EntityExchangeResult<String> response = restClient
                .post()
                .uri("/admin/updatesequence")
                .header("x-gsc-username", "gabe")
                .header("x-gsc-roles", "ROLE_ADMIN")
                .exchange()
                .returnResult(String.class);
        assertThat(response.getStatus()).isEqualTo(FORBIDDEN);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/rest/workspaces", "/rest/workspaces.json", "/rest/workspaces.xml"})
    void deniedReadGetsAccessDeniedPage(String uri) {
        EntityExchangeResult<String> response = requestWithoutAdminRole(GET, uri);
        assertAccessDeniedPage(response);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/rest/workspaces", "/rest/workspaces.json", "/rest/workspaces.xml"})
    void deniedWriteGetsAccessDeniedPage(String uri) {
        EntityExchangeResult<String> response = requestWithoutAdminRole(POST, uri);
        assertAccessDeniedPage(response);
    }

    // The link of the page is relative to the URL of the denied request, three directories below the root here
    @Test
    void deniedPageLinksToTheWebUI() {
        EntityExchangeResult<String> response = requestWithoutAdminRole(GET, "/rest/security/usergroup/users.json");

        assertAccessDeniedPage(response);
        assertThat(response.getResponseBody()).contains("<base href=\"../../../\" />");
    }

    /** Sends a request authenticated by the gateway headers, for a user without the admin role. */
    private EntityExchangeResult<String> requestWithoutAdminRole(HttpMethod method, String uri) {
        return restClient
                .method(method)
                .uri(uri)
                .header("x-gsc-username", "gabe")
                .header("x-gsc-roles", "ROLE_USER")
                .exchange()
                .returnResult(String.class);
    }

    private static void assertAccessDeniedPage(EntityExchangeResult<String> response) {
        assertThat(response.getStatus()).isEqualTo(FORBIDDEN);
        assertThat(response.getResponseBody()).contains("Access Denied");
    }

    @Test
    void testBasicAdminAccess() {
        authenticateAsAdmin();
        testPathExtensionContentType("/rest", TEXT_HTML);
        testPathExtensionContentType("/rest/index", TEXT_HTML);
    }

    @Test
    void testDefaultContentType() {
        authenticateAsAdmin();
        testPathExtensionContentType("/rest/workspaces", APPLICATION_JSON);
        testPathExtensionContentType("/rest/layers", APPLICATION_JSON);
    }

    @Test
    void testPathExtensionContentNegotiation() {
        authenticateAsAdmin();
        testPathExtensionContentType("/rest/styles/line.json", APPLICATION_JSON);
        testPathExtensionContentType("/rest/styles/line.xml", APPLICATION_XML);
        testPathExtensionContentType("/rest/styles/line.html", TEXT_HTML);
        testPathExtensionContentType("/rest/styles/line.sld", MediaType.valueOf(SLDHandler.MIMETYPE_10));

        testPathExtensionContentType("/rest/workspaces.html", TEXT_HTML);
        testPathExtensionContentType("/rest/workspaces.xml", APPLICATION_XML);
        testPathExtensionContentType("/rest/workspaces.json", APPLICATION_JSON);
    }

    /**
     * Any {@code /rest/resource/**} path containing the {@code /gwc} character sequence returned a 500 NPE ("Cannot
     * invoke String.substring(int) because path is null"), because the servlet filters that rebuild
     * {@code getPathInfo()} mistook such URIs for GeoWebCache requests. See issue #913.
     */
    @Test
    void testResourceEndpointPathContainingGwc() {
        authenticateAsAdmin();

        EntityExchangeResult<String> response =
                restClient.get().uri("/rest/resource/gwc-gs.xml").exchange().returnResult(String.class);
        assertThat(response.getStatus()).isEqualTo(OK);
        assertThat(response.getResponseBody()).contains("GeoServerGWCConfig");

        response = restClient.get().uri("/rest/resource/gwcfoo").exchange().returnResult(String.class);
        assertThat(response.getStatus()).isEqualTo(NOT_FOUND);
    }

    /** Directory variant of issue #913: listing a directory whose name starts with {@code gwc} */
    @Test
    void testResourceEndpointDirectoryNameContainingGwc() {
        authenticateAsAdmin();

        try {
            putTextResource("/rest/resource/gwc913dir/child.txt", "issue #913 directory probe");

            EntityExchangeResult<String> listing =
                    restClient.get().uri("/rest/resource/gwc913dir").exchange().returnResult(String.class);
            assertThat(listing.getStatus()).isEqualTo(OK);
            assertThat(listing.getResponseBody()).contains("child.txt");
        } finally {
            deleteResourceQuietly("/rest/resource/gwc913dir");
        }
    }

    /** Round trip through the resource REST API on a file path containing {@code /gwc}, see issue #913 */
    @Test
    void testResourceEndpointRoundTripOnGwcPrefixedFileName() {
        authenticateAsAdmin();

        String file = "/rest/resource/styles/gwc-913-probe.txt";
        String contents = "issue #913 round trip probe";
        try {
            putTextResource(file, contents);

            EntityExchangeResult<String> get =
                    restClient.get().uri(file).exchange().returnResult(String.class);
            assertThat(get.getStatus()).isEqualTo(OK);
            assertThat(get.getResponseBody()).isEqualTo(contents);

            ExchangeResult delete = restClient.delete().uri(file).exchange().returnResult();
            assertThat(delete.getStatus()).isEqualTo(OK);

            EntityExchangeResult<String> afterDelete =
                    restClient.get().uri(file).exchange().returnResult(String.class);
            assertThat(afterDelete.getStatus()).isEqualTo(NOT_FOUND);
        } finally {
            deleteResourceQuietly(file);
        }
    }

    private void putTextResource(String path, String contents) {
        ExchangeResult put = restClient
                .put()
                .uri(path)
                .contentType(MediaType.TEXT_PLAIN)
                .body(contents)
                .exchange()
                .returnResult();
        assertThat(put.getStatus()).isIn(OK, CREATED);
    }

    private void deleteResourceQuietly(String path) {
        try {
            restClient.delete().uri(path).exchange();
        } catch (RuntimeException _) {
            // ignore, the assertion failure is the interesting outcome
        }
    }

    /**
     * Serializing a stored configuration object depends on an {@link XStreamPersisterInitializer} that knows its type.
     * Those beans used to be registered only by the service that consumes them, leaving this one to rewrite complex
     * metadata map values as their {@code toString()}. See issue #872.
     */
    @Test
    void configSerializationInitializersPresent() {
        assertThat(context.getBeansOfType(XStreamPersisterInitializer.class).values())
                .as("every service must be able to serialize stored configuration objects (issue #872)")
                .hasAtLeastOneElementOfType(WFSXStreamPersisterInitializer.class)
                .hasAtLeastOneElementOfType(OGCAPIXStreamPersisterInitializer.class)
                .hasAtLeastOneElementOfType(FilterConformanceXStreamPersisterInitializer.class)
                .hasAtLeastOneElementOfType(FeatureServiceXStreamPersisterInitializer.class)
                .hasAtLeastOneElementOfType(InspireXStreamPersisterInitializer.class);
    }

    /**
     * Reading the WFS settings and writing the same document back used to replace the OGC API Features conformance
     * object with the string returned by its {@code toString()}, breaking the WFS service with a
     * {@code ClassCastException}. See issue #872.
     */
    @Test
    void wfsSettingsRoundTripPreservesOgcApiFeaturesConformance() {
        authenticateAsAdmin();

        try {
            storeFeatureConformance();

            String settings = getWfsSettings();
            putWfsSettings(settings);

            WFSInfo wfs = geoServer.getService(WFSInfo.class);
            assertThat(wfs.getMetadata().get(FeatureConformance.METADATA_KEY))
                    .as("a REST settings round trip must preserve the conformance object type (issue #872)")
                    .isInstanceOf(FeatureConformance.class);

            FeatureConformance conformance = FeatureConformance.configuration(wfs);
            assertThat(conformance.isCore()).isTrue();
            assertThat(conformance.isPropertySelection()).isTrue();
        } finally {
            removeFeatureConformance();
        }
    }

    /**
     * The {@code ogcApiLinks} metadata entry of a resource used to come back from a REST round trip as the string
     * returned by {@code ArrayList.toString()}. See issue #872.
     */
    @Test
    void featureTypeRoundTripPreservesOgcApiLinks(@TempDir Path storeDirectory) throws IOException {
        authenticateAsAdmin();

        try {
            createVectorLayer(storeDirectory, "ogcapilinks", "ogcapilinksstore", "roads");
            storeOgcApiLinks("ogcapilinks", "roads");

            roundTripFeatureType("ogcapilinks", "ogcapilinksstore", "roads");

            Object links = catalog.getFeatureTypeByName("ogcapilinks", "roads")
                    .getMetadata()
                    .get(LinkInfo.LINKS_METADATA_KEY);
            assertThat(links)
                    .as("a REST round trip must preserve the OGC API links (issue #872)")
                    .asInstanceOf(list(LinkInfo.class))
                    .singleElement()
                    .extracting(LinkInfo::getHref)
                    .isEqualTo("http://example.com/roads.gpkg");
        } finally {
            dropVectorLayerTree("ogcapilinks", "ogcapilinksstore", "roads");
        }
    }

    /**
     * The {@code storedQueryConfiguration} metadata entry of a cascaded WFS feature type used to come back from a REST
     * round trip as a string. See issue #872.
     */
    @Test
    void featureTypeRoundTripPreservesStoredQueryConfiguration(@TempDir Path storeDirectory) throws IOException {
        authenticateAsAdmin();

        try {
            createVectorLayer(storeDirectory, "storedquery", "storedquerystore", "roads");
            storeStoredQueryConfiguration("storedquery", "roads");

            roundTripFeatureType("storedquery", "storedquerystore", "roads");

            Object configuration = catalog.getFeatureTypeByName("storedquery", "roads")
                    .getMetadata()
                    .get(FeatureTypeInfo.STORED_QUERY_CONFIGURATION);
            assertThat(configuration)
                    .as("a REST round trip must preserve the cascaded stored query configuration (issue #872)")
                    .asInstanceOf(type(StoredQueryConfiguration.class))
                    .extracting(StoredQueryConfiguration::getStoredQueryId)
                    .isEqualTo("urn:ogc:def:query:OGC-WFS::GetFeatureById");
        } finally {
            dropVectorLayerTree("storedquery", "storedquerystore", "roads");
        }
    }

    private void storeOgcApiLinks(String workspace, String featureType) {
        ArrayList<LinkInfo> links = new ArrayList<>();
        links.add(new LinkInfoImpl("enclosure", "application/geopackage+sqlite3", "http://example.com/roads.gpkg"));

        FeatureTypeInfo info = catalog.getFeatureTypeByName(workspace, featureType);
        info.getMetadata().put(LinkInfo.LINKS_METADATA_KEY, links);
        catalog.save(info);
    }

    private void storeStoredQueryConfiguration(String workspace, String featureType) {
        StoredQueryConfiguration configuration = new StoredQueryConfiguration();
        configuration.setStoredQueryId("urn:ogc:def:query:OGC-WFS::GetFeatureById");

        FeatureTypeInfo info = catalog.getFeatureTypeByName(workspace, featureType);
        info.getMetadata().put(FeatureTypeInfo.STORED_QUERY_CONFIGURATION, configuration);
        catalog.save(info);
    }

    private void roundTripFeatureType(String workspace, String store, String featureType) {
        String uri = "/rest/workspaces/%s/datastores/%s/featuretypes/%s.json".formatted(workspace, store, featureType);

        EntityExchangeResult<String> get = restClient.get().uri(uri).exchange().returnResult(String.class);
        assertThat(get.getStatus()).isEqualTo(OK);

        EntityExchangeResult<String> put = restClient
                .put()
                .uri(uri)
                .contentType(APPLICATION_JSON)
                .body(get.getResponseBody())
                .exchange()
                .returnResult(String.class);
        assertThat(put.getStatus()).isEqualTo(OK);
    }

    private void storeFeatureConformance() {
        FeatureConformance conformance = new FeatureConformance();
        conformance.setCore(Boolean.TRUE);
        conformance.setPropertySelection(Boolean.TRUE);

        WFSInfo wfs = geoServer.getService(WFSInfo.class);
        wfs.getMetadata().put(FeatureConformance.METADATA_KEY, conformance);
        geoServer.save(wfs);
    }

    private void removeFeatureConformance() {
        WFSInfo wfs = geoServer.getService(WFSInfo.class);
        wfs.getMetadata().remove(FeatureConformance.METADATA_KEY);
        geoServer.save(wfs);
    }

    private String getWfsSettings() {
        EntityExchangeResult<String> response = restClient
                .get()
                .uri("/rest/services/wfs/settings.json")
                .exchange()
                .returnResult(String.class);
        assertThat(response.getStatus()).isEqualTo(OK);
        return response.getResponseBody();
    }

    private void putWfsSettings(String settings) {
        EntityExchangeResult<String> response = restClient
                .put()
                .uri("/rest/services/wfs/settings")
                .contentType(APPLICATION_JSON)
                .body(settings)
                .exchange()
                .returnResult(String.class);
        assertThat(response.getStatus()).isEqualTo(OK);
    }

    protected void testPathExtensionContentType(String uri, MediaType expected) {
        EntityExchangeResult<String> response =
                restClient.get().uri(uri).exchange().returnResult(String.class);
        assertThat(response.getStatus()).isEqualTo(OK);
        assertThat(response.getResponseHeaders().getContentType()).isEqualTo(expected);
    }

    /**
     * Tests the service-specific conditional annotations.
     *
     * <p>Verifies that only the REST conditional bean is activated in this service, based on the
     * geoserver.service.restconfig.enabled=true property set in bootstrap.yml. This test relies on the
     * ConditionalTestAutoConfiguration class from the extensions-core test-jar, which contains beans conditionally
     * activated based on each GeoServer service type.
     */
    @Test
    void testServiceConditionalAnnotations() {
        // This should exist in REST service
        assertThat(context.containsBean("restConditionalBean")).isTrue();

        ConditionalTestAutoConfiguration.ConditionalTestBean bean =
                context.getBean("restConditionalBean", ConditionalTestAutoConfiguration.ConditionalTestBean.class);
        assertThat(bean.getServiceName()).isEqualTo("REST");

        // These should not exist in REST service
        assertThat(context.containsBean("wfsConditionalBean")).isFalse();
        assertThat(context.containsBean("wcsConditionalBean")).isFalse();
        assertThat(context.containsBean("wmsConditionalBean")).isFalse();
        assertThat(context.containsBean("wpsConditionalBean")).isFalse();
        assertThat(context.containsBean("webUiConditionalBean")).isFalse();
    }

    @Test
    void putStyleInfoAsSLDWithContentTypeHeader() throws Exception {
        final String name = "StyleWithContentType";
        final String uri = "/rest/styles/%s".formatted(name);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.valueOf(SLDHandler.MIMETYPE_10));
        final String sldXml = newSLDXML(name);

        testPutStyle(name, uri, sldXml, headers);
    }

    @Test
    void putStyleAsSLDWithExtension() throws Exception {
        final String name = "StyleWithExtension";
        final String uri = "/rest/styles/%s.sld".formatted(name);
        final String sldXml = newSLDXML(name);

        testPutStyle(name, uri, sldXml, new HttpHeaders());
    }

    private void testPutStyle(final String name, final String uri, String sldXml, HttpHeaders headers)
            throws IOException {
        StyleInfo styleInfo = catalog.getFactory().createStyle();
        styleInfo.setName(name);
        styleInfo.setFormat(SLDHandler.FORMAT);
        styleInfo.setFormatVersion(SLDHandler.VERSION_10);
        styleInfo.setFilename(name + ".sld");
        catalog.add(styleInfo);

        authenticateAsAdmin();

        EntityExchangeResult<String> response = restClient
                .put()
                .uri(uri)
                .headers(requestHeaders -> requestHeaders.addAll(headers))
                .body(sldXml)
                .exchange()
                .returnResult(String.class);

        assertThat(response.getStatus()).isEqualTo(OK);

        styleInfo = catalog.getStyleByName(name);
        assertThat(styleInfo).isNotNull();

        Style style = styleInfo.getStyle();

        ByteArrayOutputStream out = new ByteArrayOutputStream();

        SLDHandler handler = new SLDHandler();
        handler.encode(Styles.sld(style), SLDHandler.VERSION_10, false, out);
        String encoded = new String(out.toByteArray());
        assertTrue(encoded.contains("<sld:Name>%s</sld:Name>".formatted(name)));
    }

    private String newSLDXML(String name) {
        return """
                <sld:StyledLayerDescriptor xmlns:sld='http://www.opengis.net/sld'>
                <sld:NamedLayer>
                <sld:Name>%s</sld:Name>
                <sld:UserStyle>
                <sld:Name>foo</sld:Name>
                <sld:FeatureTypeStyle>
                <sld:Name>foo</sld:Name>
                </sld:FeatureTypeStyle>
                </sld:UserStyle>
                </sld:NamedLayer>
                </sld:StyledLayerDescriptor>
                """
                .formatted(name);
    }
}
