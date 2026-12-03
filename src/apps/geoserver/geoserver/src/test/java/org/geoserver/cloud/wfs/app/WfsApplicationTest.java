/* (c) 2020 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */

package org.geoserver.cloud.wfs.app;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.geoserver.catalog.Catalog;
import org.geoserver.catalog.CatalogBuilder;
import org.geoserver.catalog.DataStoreInfo;
import org.geoserver.catalog.FeatureTypeInfo;
import org.geoserver.catalog.NamespaceInfo;
import org.geoserver.catalog.WorkspaceInfo;
import org.geoserver.cloud.autoconfigure.extensions.test.ConditionalTestAutoConfiguration;
import org.geoserver.cloud.geoserver.GeoServerApplication;
import org.geoserver.wfs.DefaultWebFeatureService;
import org.geoserver.wms.WMS;
import org.geotools.feature.NameImpl;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.xmlunit.assertj3.XmlAssert;

@AutoConfigureRestTestClient
@SpringBootTest(
        classes = GeoServerApplication.class,
        webEnvironment = WebEnvironment.RANDOM_PORT,
        properties = {"geoserver.services=wfs"})
abstract class WfsApplicationTest {

    protected RestTestClient restClient = RestTestClient.bindToServer()
            .defaultHeaders(headers -> headers.setBasicAuth("admin", "geoserver"))
            .build();

    @Autowired
    protected ApplicationContext context;

    @Autowired
    @Qualifier("rawCatalog")
    private Catalog catalog;

    @Test
    void owsGetCapabilitiesSmokeTest(@LocalServerPort int servicePort) {
        String url = "http://localhost:%d/ows?SERVICE=WFS&REQUEST=GETCAPABILITIES&VERSION=1.1.0".formatted(servicePort);
        String caps = getResponseBody(url);
        Map<String, String> nscontext = Map.of("wfs", "http://www.opengis.net/wfs");
        XmlAssert.assertThat(caps).withNamespaceContext(nscontext).hasXPath("/wfs:WFS_Capabilities");
    }

    @Test
    void wfsGetCapabilitiesSmokeTest(@LocalServerPort int servicePort) {
        String url = "http://localhost:%d/wfs?SERVICE=WFS&REQUEST=GETCAPABILITIES&VERSION=1.1.0".formatted(servicePort);
        String caps = getResponseBody(url);
        Map<String, String> nscontext = Map.of("wfs", "http://www.opengis.net/wfs");
        XmlAssert.assertThat(caps).withNamespaceContext(nscontext).hasXPath("/wfs:WFS_Capabilities");
    }

    // The gateway sends the public base path, such as /geoserver/cloud, in X-Forwarded-Prefix
    @Test
    void capabilitiesUseForwardedPrefix(@LocalServerPort int servicePort) {
        String url = "http://localhost:%d/wfs?SERVICE=WFS&REQUEST=GETCAPABILITIES&VERSION=1.1.0".formatted(servicePort);

        EntityExchangeResult<String> response = restClient
                .get()
                .uri(url)
                .header("X-Forwarded-Proto", "https")
                .header("X-Forwarded-Host", "example.com")
                .header("X-Forwarded-Prefix", "/geoserver/cloud")
                .exchange()
                .returnResult(String.class);

        assertThat(response.getResponseBody()).contains("https://example.com/geoserver/cloud/wfs");
    }

    @Test
    void wfsGetCapabilitiesOutputFormatsTest(@LocalServerPort int servicePort) {
        String url = "http://localhost:%d/wfs?SERVICE=WFS&REQUEST=GETCAPABILITIES&VERSION=1.1.0".formatted(servicePort);
        String caps = getResponseBody(url);

        Map<String, String> nscontext =
                Map.of("wfs", "http://www.opengis.net/wfs", "ows", "http://www.opengis.net/ows");
        XmlAssert xmlAssert = XmlAssert.assertThat(caps).withNamespaceContext(nscontext);
        xmlAssert.hasXPath(
                "//ows:Operation[@name='GetFeature']/ows:Parameter[@name='outputFormat']/ows:Value[text()='DXF']");
        xmlAssert.hasXPath(
                "//ows:Operation[@name='GetFeature']/ows:Parameter[@name='outputFormat']/ows:Value[text()='DXF-ZIP']");
        xmlAssert.hasXPath(
                "//ows:Operation[@name='GetFeature']/ows:Parameter[@name='outputFormat']/ows:Value[text()='application/flatgeobuf']");
    }

    @Test
    void wfs20UnknownTypeNameIs400(@LocalServerPort int servicePort) {
        String url = "http://localhost:%d/wfs?SERVICE=WFS&VERSION=2.0.0&REQUEST=GetFeature&TYPENAMES=topp:doesnotexist"
                .formatted(servicePort);

        EntityExchangeResult<String> response =
                restClient.get().uri(url).exchange().returnResult(String.class);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        Map<String, String> nscontext = Map.of("ows", "http://www.opengis.net/ows/1.1");
        XmlAssert.assertThat(response.getResponseBody())
                .withNamespaceContext(nscontext)
                .valueByXPath("/ows:ExceptionReport/@version")
                .isEqualTo("2.0.0");
    }

    /**
     * Tests the service-specific conditional annotations.
     *
     * <p>Verifies that only the WFS conditional bean is activated in this service, based on the
     * geoserver.service.wfs.enabled=true property set in bootstrap.yml. This test relies on the
     * ConditionalTestAutoConfiguration class from the extensions-core test-jar, which contains beans conditionally
     * activated based on each GeoServer service type.
     */
    @Test
    void testServiceConditionalAnnotations() {
        // This should exist in WFS service
        assertThat(context.containsBean("wfsConditionalBean")).isTrue();

        ConditionalTestAutoConfiguration.ConditionalTestBean bean =
                context.getBean("wfsConditionalBean", ConditionalTestAutoConfiguration.ConditionalTestBean.class);
        assertThat(bean.getServiceName()).isEqualTo("WFS");

        // These should not exist in WFS service
        assertThat(context.containsBean("wmsConditionalBean")).isFalse();
        assertThat(context.containsBean("wcsConditionalBean")).isFalse();
        assertThat(context.containsBean("wpsConditionalBean")).isFalse();
        assertThat(context.containsBean("restConditionalBean")).isFalse();
        assertThat(context.containsBean("webUiConditionalBean")).isFalse();
    }

    /**
     * A wfs-only instance runs neither the WMS service nor GeoWebCache, which never shipped with the wfs application
     * and would otherwise pull a minimal WMS in for its {@code coalescedRequestSplitter}.
     */
    @Test
    void roleIsolationOnlyWfsEnabled() {
        assertThat(context.getBeansOfType(WMS.class)).isEmpty();
        assertThat(context.containsBean("gwcFacade")).isFalse();
        assertThat(context.getBeanNamesForType(DefaultWebFeatureService.class)).isNotEmpty();
    }

    @Test
    void workspaceServiceGetFeatureWithUnqualifiedTypeName(@LocalServerPort int port) throws Exception {
        createTestWorkspaces();
        String wsa = getFeatureAsJson(port, "wsa");
        assertThat(wsa)
                .as("the wsa virtual service should not crash on the unqualified typeName")
                .doesNotContain("ClassCastException", "cannot be cast")
                .as("the wsa virtual service should return wsa's own 'roads' feature")
                .contains("FeatureCollection")
                .contains("wsa road")
                .doesNotContain("wsb road");

        String wsb = getFeatureAsJson(port, "wsb");
        assertThat(wsb)
                .as("the wsb virtual service should resolve the same unqualified name to its own feature")
                .contains("FeatureCollection")
                .contains("wsb road")
                .doesNotContain("wsa road");
    }

    private void createTestWorkspaces() throws Exception {
        if (catalog.getWorkspaceByName("base") != null
                && catalog.getWorkspaceByName("wsa") != null
                && catalog.getWorkspaceByName("wsb") != null) {
            return;
        }
        // "base" is added first and so becomes the default workspace; it does NOT publish "roads",
        // so the unqualified lookup is not short-circuited by the default namespace and must fall
        // back to ANY_NAMESPACE.
        addWorkspace("base");
        addWorkspace("wsa");
        addWorkspace("wsb");
        publishRoads("wsa", "wsa road");
        publishRoads("wsb", "wsb road");
    }

    private String getFeatureAsJson(int port, String workspace) {
        String url =
                "http://localhost:%d/%s/wfs?SERVICE=WFS&VERSION=2.0.0&REQUEST=GetFeature&TYPENAMES=roads&outputFormat=application/json"
                        .formatted(port, workspace);
        return getResponseBody(url);
    }

    private String getResponseBody(String url) {
        return restClient.get().uri(url).exchange().returnResult(String.class).getResponseBody();
    }

    private void addWorkspace(String name) {
        WorkspaceInfo ws = catalog.getFactory().createWorkspace();
        ws.setName(name);
        catalog.add(ws);
        NamespaceInfo ns = catalog.getFactory().createNamespace();
        ns.setPrefix(name);
        ns.setURI("http://%s.example".formatted(name));
        catalog.add(ns);
    }

    private void publishRoads(String workspaceName, String featureLabel) throws Exception {
        WorkspaceInfo ws = catalog.getWorkspaceByName(workspaceName);
        NamespaceInfo ns = catalog.getNamespaceByPrefix(workspaceName);

        Path dir = Files.createTempDirectory("propstore-" + workspaceName + "-");
        String properties =
                """
                _=id:Integer,name:String,geom:Point:srid=4326
                roads.1=1|%s|POINT(1 1)
                """
                        .formatted(featureLabel);
        Files.writeString(dir.resolve("roads.properties"), properties);

        DataStoreInfo store = catalog.getFactory().createDataStore();
        store.setName(workspaceName + "-roads-store");
        store.setWorkspace(ws);
        store.setType("Properties");
        store.getConnectionParameters().put("directory", dir.toFile().getAbsolutePath());
        store.getConnectionParameters().put("namespace", ns.getURI());
        store.setEnabled(true);
        catalog.add(store);

        CatalogBuilder cb = new CatalogBuilder(catalog);
        cb.setStore(store);
        FeatureTypeInfo ft = cb.buildFeatureType(new NameImpl(ns.getURI(), "roads"));
        cb.setupBounds(ft);
        catalog.add(ft);
        catalog.add(cb.buildLayer(ft));
    }
}
