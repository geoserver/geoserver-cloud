/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */

package org.geoserver.cloud.gateway.app;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Integration test for gateway-webmvc using a live echo-server container to verify StripBasePath, SecureHeaders, and
 * CORS end-to-end.
 *
 * @since 3.0.0
 */
@SpringBootTest(classes = GatewayMvcApplication.class, webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@AutoConfigureTestRestTemplate
@Testcontainers(disabledWithoutDocker = true)
// Trusted proxies: an address unused by the tests, which send their requests from 127.0.0.1
@TestPropertySource(properties = "geoserver.gateway.trusted-proxies=10\\.9\\.8\\.7")
class GatewayMvcApplicationIT {

    @SuppressWarnings("resource")
    @Container
    static GenericContainer<?> echoServer = new GenericContainer<>("jmalloc/echo-server").withExposedPorts(8080);

    @DynamicPropertySource
    static void registerRoutes(DynamicPropertyRegistry registry) {
        String echoUri = "http://%s:%d".formatted(echoServer.getHost(), echoServer.getMappedPort(8080));

        // Route: StripBasePath + SecureHeaders
        registry.add("spring.cloud.gateway.server.webmvc.routes[0].id", () -> "echo-strip");
        registry.add("spring.cloud.gateway.server.webmvc.routes[0].uri", () -> echoUri);
        registry.add("spring.cloud.gateway.server.webmvc.routes[0].predicates[0]", () -> "Path=/geoserver/cloud/**");
        registry.add("spring.cloud.gateway.server.webmvc.routes[0].filters[0]", () -> "StripBasePath=/geoserver/cloud");
        registry.add("spring.cloud.gateway.server.webmvc.routes[0].filters[1]", () -> "SecureHeaders");

        // Route: direct access with SecureHeaders
        String r1 = "spring.cloud.gateway.server.webmvc.routes[1]";
        registry.add(r1 + ".id", () -> "echo-direct");
        registry.add(r1 + ".uri", () -> echoUri);
        registry.add(r1 + ".predicates[0]", () -> "Path=/echo/**");
        registry.add(r1 + ".filters[0]", () -> "SecureHeaders");

        // Route: points to a closed port on localhost to test ProxyExceptionFilter.
        // Connection is refused immediately, no timeout needed.
        String r2 = "spring.cloud.gateway.server.webmvc.routes[2]";
        registry.add(r2 + ".id", () -> "dead-backend");
        registry.add(r2 + ".uri", () -> "http://localhost:1"); // port 1: always refused
        registry.add(r2 + ".predicates[0]", () -> "Path=/dead/**");

        // Routes: /ows requests by their service, then the ones of no service route answered by the gateway, in front
        // of
        // a catch-all route
        String r3 = "spring.cloud.gateway.server.webmvc.routes[3]";
        registry.add(r3 + ".id", () -> "ows-wfs");
        registry.add(r3 + ".uri", () -> echoUri);
        registry.add(r3 + ".predicates[0]", () -> "Path=/services/ows,/services/{workspace}/ows");
        registry.add(r3 + ".predicates[1]", () -> "RegExpQuery=(?i:service),(?i:wfs)");
        registry.add(r3 + ".filters[0]", () -> "AddRequestHeader=X-Test-Route, wfs");
        String r4 = "spring.cloud.gateway.server.webmvc.routes[4]";
        registry.add(r4 + ".id", () -> "ows-no-service");
        registry.add(r4 + ".uri", () -> "no://op");
        registry.add(r4 + ".predicates[0]", () -> "Path=/services/ows,/services/{workspace}/ows");
        registry.add(r4 + ".filters[0]", () -> "SecureHeaders");
        registry.add(r4 + ".filters[1]", () -> "OwsNoService");
        String r5 = "spring.cloud.gateway.server.webmvc.routes[5]";
        registry.add(r5 + ".id", () -> "ows-catch-all");
        registry.add(r5 + ".uri", () -> echoUri);
        registry.add(r5 + ".predicates[0]", () -> "Path=/services/**");
        registry.add(r5 + ".filters[0]", () -> "AddRequestHeader=X-Test-Route, webui");

        // CORS configuration
        registry.add(
                "spring.cloud.gateway.server.webmvc.globalcors.cors-configurations.[/**].allowed-origins[0]",
                () -> "https://allowed.example.com");
        registry.add(
                "spring.cloud.gateway.server.webmvc.globalcors.cors-configurations.[/**].allowed-methods[0]",
                () -> "GET");
        registry.add(
                "spring.cloud.gateway.server.webmvc.globalcors.cors-configurations.[/**].allowed-methods[1]",
                () -> "POST");
        registry.add(
                "spring.cloud.gateway.server.webmvc.globalcors.cors-configurations.[/**].allowed-methods[2]",
                () -> "OPTIONS");
    }

    @Autowired
    TestRestTemplate testRestTemplate;

    // --- StripBasePath tests ---

    @Test
    void stripBasePath_stripsPrefix() {
        ResponseEntity<String> response =
                testRestTemplate.getForEntity("/geoserver/cloud/ows?service=wfs", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        String body = response.getBody();
        assertThat(body).contains("GET /ows?service=wfs").doesNotContain("/geoserver/cloud/ows");
    }

    @Test
    void stripBasePath_deepPath() {
        ResponseEntity<String> response = testRestTemplate.getForEntity("/geoserver/cloud/wms/reflect", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        String body = response.getBody();
        assertThat(body).contains("GET /wms/reflect").doesNotContain("/geoserver/cloud/wms");
    }

    // Regression tests for #693: a bare '=' inside a query value (CQL_FILTER=a=1, viewparams=a:b=c) made the
    // upstream stripPrefix rebuild of the URI throw, and the gateway answered 500 to a request the service accepts.

    @Test
    void stripBasePath_keepsBareEqualsSignInQuery() {
        ResponseEntity<String> response = getVerbatim("/geoserver/cloud/ows?CQL_FILTER=1=1");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(decodedRequestLine(response.getBody())).isEqualTo("GET /ows?CQL_FILTER=1=1 HTTP/1.1");
        assertThat(response.getBody()).contains("X-Forwarded-Prefix: /geoserver/cloud");
    }

    @Test
    void stripBasePath_keepsPercentEncodedQuery() {
        ResponseEntity<String> response = getVerbatim("/geoserver/cloud/ows?layers=a%3Db%20c");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(decodedRequestLine(response.getBody())).isEqualTo("GET /ows?layers=a=b c HTTP/1.1");
    }

    /** Sends the path and query exactly as given, bypassing the URI template encoding of the String overloads. */
    private ResponseEntity<String> getVerbatim(String pathAndQuery) {
        URI uri = URI.create(testRestTemplate.getRootUri() + pathAndQuery);
        return testRestTemplate.getForEntity(uri, String.class);
    }

    /** The request line as echoed by the backend, percent-decoded. */
    private static String decodedRequestLine(String echoedRequest) {
        String requestLine = echoedRequest
                .lines()
                .filter(line -> line.startsWith("GET ") || line.startsWith("POST "))
                .findFirst()
                .orElseThrow();
        return URLDecoder.decode(requestLine, StandardCharsets.UTF_8);
    }

    // --- SecureHeaders tests ---

    @Test
    void secureHeaders_present() {
        ResponseEntity<String> response = testRestTemplate.getForEntity("/echo/test", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        HttpHeaders headers = response.getHeaders();
        assertThat(headers.getFirst("X-Frame-Options")).isNotNull();
        assertThat(headers.getFirst("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(headers.getFirst("Strict-Transport-Security")).isNotNull();
        assertThat(headers.getFirst("Referrer-Policy")).isNotNull();
    }

    // --- Request id tests ---
    // The gateway sends its request id to the services, to log a request with the same id in both. It ignores the
    // request ids sent by clients other than the trusted proxies.

    @Test
    void requestId_forwarded() {
        ResponseEntity<String> response = testRestTemplate.getForEntity("/echo/test", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(echoedHeader(response.getBody(), "X-Request-ID")).isNotBlank();
    }

    @Test
    void requestId_ignoresClientValue() {
        String echoedRequest = getEchoWithHeaders(Map.of("X-Request-ID", "client-request-id"));

        assertThat(echoedHeader(echoedRequest, "X-Request-ID")).isNotBlank().isNotEqualTo("client-request-id");
    }

    @Test
    void requestId_dropsTraceId() {
        String echoedRequest = getEchoWithHeaders(Map.of("trace-id", "client-trace-id"));

        assertThat(echoedHeader(echoedRequest, "trace-id")).isNull();
        assertThat(echoedHeader(echoedRequest, "X-Request-ID")).isNotEqualTo("client-trace-id");
    }

    // Any client can set X-Forwarded-For to the address of a trusted proxy
    @Test
    void requestId_ignoresForwardedFor() {
        Map<String, String> headers = Map.of("X-Forwarded-For", "10.9.8.7", "X-Request-ID", "client-request-id");
        String echoedRequest = getEchoWithHeaders(headers);

        assertThat(echoedHeader(echoedRequest, "X-Request-ID")).isNotEqualTo("client-request-id");
    }

    // --- Client address tests ---
    // The gateway sends the client address to the services in X-Forwarded-For. It reads the client address from the
    // X-Forwarded-For header of the request only when a trusted proxy sent the request.

    @Test
    void clientAddress_connectionAddress() {
        ResponseEntity<String> response = testRestTemplate.getForEntity("/echo/test", String.class);

        assertThat(echoedHeader(response.getBody(), "X-Forwarded-For")).isEqualTo("127.0.0.1");
    }

    @Test
    void clientAddress_ignoresForwardedFor() {
        String echoedRequest = getEchoWithHeaders(Map.of("X-Forwarded-For", "6.6.6.6"));

        assertThat(echoedHeader(echoedRequest, "X-Forwarded-For")).isEqualTo("127.0.0.1");
    }

    /** The tests send their requests from 127.0.0.1. With that address trusted, the gateway honors their headers. */
    @Nested
    @TestPropertySource(properties = "geoserver.gateway.trusted-proxies=127\\.0\\.0\\.1")
    class FromTrustedProxy {

        @Autowired
        TestRestTemplate trustedRestTemplate;

        @Test
        void clientAddress_fromForwardedFor() {
            String echoedRequest = getEchoWithHeaders(trustedRestTemplate, Map.of("X-Forwarded-For", "6.6.6.6"));

            assertThat(echoedHeader(echoedRequest, "X-Forwarded-For")).isEqualTo("6.6.6.6");
        }

        @Test
        void requestId_fromProxy() {
            String echoedRequest = getEchoWithHeaders(trustedRestTemplate, Map.of("X-Request-ID", "proxy-request-id"));

            assertThat(echoedHeader(echoedRequest, "X-Request-ID")).isEqualTo("proxy-request-id");
        }
    }

    private String getEchoWithHeaders(Map<String, String> headers) {
        return getEchoWithHeaders(testRestTemplate, headers);
    }

    private static String getEchoWithHeaders(TestRestTemplate restTemplate, Map<String, String> headers) {
        HttpHeaders requestHeaders = new HttpHeaders();
        requestHeaders.setAll(headers);
        HttpEntity<?> entity = new HttpEntity<>(requestHeaders);

        ResponseEntity<String> response = restTemplate.exchange("/echo/test", HttpMethod.GET, entity, String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return response.getBody();
    }

    /** The value of a request header as echoed by the backend, which changes the case of header names. */
    private static String echoedHeader(String echoedRequest, String name) {
        String prefix = name.toLowerCase(Locale.ROOT) + ": ";
        return echoedRequest
                .lines()
                .filter(line -> line.toLowerCase(Locale.ROOT).startsWith(prefix))
                .map(line -> line.substring(prefix.length()))
                .findFirst()
                .orElse(null);
    }

    // --- CORS tests ---

    @Test
    void cors_preflight_allowed() {
        HttpHeaders requestHeaders = new HttpHeaders();
        requestHeaders.set("Origin", "https://allowed.example.com");
        requestHeaders.set("Access-Control-Request-Method", "GET");
        HttpEntity<?> entity = new HttpEntity<>(requestHeaders);

        ResponseEntity<String> response =
                testRestTemplate.exchange("/echo/test", HttpMethod.OPTIONS, entity, String.class);

        assertThat(response.getHeaders().getFirst("Access-Control-Allow-Origin"))
                .isEqualTo("https://allowed.example.com");
    }

    @Test
    void cors_simpleRequest_allowed() {
        HttpHeaders requestHeaders = new HttpHeaders();
        requestHeaders.set("Origin", "https://allowed.example.com");
        HttpEntity<?> entity = new HttpEntity<>(requestHeaders);

        ResponseEntity<String> response = testRestTemplate.exchange("/echo/test", HttpMethod.GET, entity, String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getFirst("Access-Control-Allow-Origin"))
                .isEqualTo("https://allowed.example.com");
    }

    @Test
    void cors_disallowedOrigin() {
        HttpHeaders requestHeaders = new HttpHeaders();
        requestHeaders.set("Origin", "https://evil.example.com");
        HttpEntity<?> entity = new HttpEntity<>(requestHeaders);

        ResponseEntity<String> response = testRestTemplate.exchange("/echo/test", HttpMethod.GET, entity, String.class);

        assertThat(response.getHeaders().getFirst("Access-Control-Allow-Origin"))
                .isNull();
    }

    // --- Content-Type preservation tests ---
    // Regression tests: the gateway must not alter Content-Type headers when proxying requests.
    // Spring Boot's CharacterEncodingFilter (HttpEncodingAutoConfiguration) appends ';charset=UTF-8'
    // to all Content-Type headers, which breaks downstream services that rely on exact media type
    // matching (e.g. GeoServer's CoverageStoreFileController rejects 'application/zip;charset=UTF-8').

    @Test
    void contentType_applicationZip_preservedOnPut() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType("application/zip"));
        HttpEntity<byte[]> entity = new HttpEntity<>(new byte[] {0x50, 0x4b, 0x03, 0x04}, headers);

        ResponseEntity<String> response = testRestTemplate.exchange("/echo/test", HttpMethod.PUT, entity, String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        String echoedRequest = response.getBody();
        assertThat(echoedRequest).contains("Content-Type: application/zip").doesNotContain("charset");
    }

    @Test
    void contentType_applicationZip_preservedOnPost() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType("application/zip"));
        HttpEntity<byte[]> entity = new HttpEntity<>(new byte[] {0x50, 0x4b, 0x03, 0x04}, headers);

        ResponseEntity<String> response =
                testRestTemplate.exchange("/echo/test", HttpMethod.POST, entity, String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        String echoedRequest = response.getBody();
        assertThat(echoedRequest).contains("Content-Type: application/zip").doesNotContain("charset");
    }

    @Test
    void contentType_textPlain_preservedOnPost() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.TEXT_PLAIN);
        HttpEntity<String> entity = new HttpEntity<>("/opt/data/file.tif", headers);

        ResponseEntity<String> response =
                testRestTemplate.exchange("/echo/test", HttpMethod.POST, entity, String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        String echoedRequest = response.getBody();
        assertThat(echoedRequest).contains("Content-Type: text/plain").doesNotContain("charset");
    }

    @Test
    void contentType_applicationJson_preservedOnPut() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<String> entity = new HttpEntity<>("{\"key\":\"value\"}", headers);

        ResponseEntity<String> response = testRestTemplate.exchange("/echo/test", HttpMethod.PUT, entity, String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        String echoedRequest = response.getBody();
        assertThat(echoedRequest).contains("Content-Type: application/json").doesNotContain("charset");
    }

    // --- /ows routing tests ---
    // Regression tests for #1157: a POST request to /ows naming its service in the body matched no service route and
    // went to the catch-all route of the web UI.

    private static final String WFS_REQUEST =
            "<wfs:GetCapabilities service=\"WFS\" xmlns:wfs=\"http://www.opengis.net/wfs\"/>";

    @Test
    void owsRouting_queryString() {
        String echoedRequest = postToOws("/services/ows?SERVICE=wfs", "application/xml", WFS_REQUEST);

        assertThat(echoedHeader(echoedRequest, "X-Test-Route")).isEqualTo("wfs");
    }

    @Test
    void owsRouting_xmlBody() {
        String echoedRequest = postToOws("/services/ows", "application/xml", WFS_REQUEST);

        assertThat(echoedHeader(echoedRequest, "X-Test-Route")).isEqualTo("wfs");
        assertThat(echoedRequest).contains("POST /services/ows HTTP/1.1").endsWith(WFS_REQUEST);
    }

    @Test
    void owsRouting_xmlBodyInWorkspace() {
        String echoedRequest = postToOws("/services/topp/ows", "text/xml", WFS_REQUEST);

        assertThat(echoedHeader(echoedRequest, "X-Test-Route")).isEqualTo("wfs");
    }

    @Test
    void owsRouting_formBody() {
        String form = "request=GetCapabilities&service=WFS";

        String echoedRequest = postToOws("/services/ows", "application/x-www-form-urlencoded", form);

        assertThat(echoedHeader(echoedRequest, "X-Test-Route")).isEqualTo("wfs");
        assertThat(echoedRequest).contains("POST /services/ows HTTP/1.1").endsWith(form);
    }

    // The gateway answers the requests of no service route, whatever the services deployed
    @Test
    void owsRouting_bodyOfAnotherService() {
        String wpsRequest = WFS_REQUEST.replace("WFS", "WPS");

        String response = postToOws("/services/ows", "application/xml", wpsRequest);

        assertThat(response).contains("ExceptionReport").contains("No service: ( WPS )");
    }

    @Test
    void owsRouting_noService() {
        ResponseEntity<String> response = testRestTemplate.getForEntity("/services/topp/ows", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_XML);
        assertThat(response.getHeaders().getFirst("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(response.getBody()).contains("ExceptionReport").contains("No service: ( OWS )");
    }

    @Test
    void owsRouting_otherPaths() {
        ResponseEntity<String> response = testRestTemplate.getForEntity("/services/web/", String.class);

        assertThat(echoedHeader(response.getBody(), "X-Test-Route")).isEqualTo("webui");
    }

    /** Posts the body to the path and returns the request echoed by the backend. */
    private String postToOws(String path, String contentType, String body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(contentType));
        HttpEntity<byte[]> entity = new HttpEntity<>(body.getBytes(StandardCharsets.UTF_8), headers);

        ResponseEntity<String> response = testRestTemplate.exchange(path, HttpMethod.POST, entity, String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return response.getBody().strip();
    }

    // --- Form post body preservation tests ---
    // Regression tests for #981: the gateway's FormFilter rebuilds form bodies from the servlet parameter map and
    // encodes them as UTF-8. Browsers omit the charset parameter on form submissions, and without it Tomcat parses the
    // body as ISO-8859-1, double-encoding every non-ASCII character on the way to the backend.

    @Test
    void formPost_withoutCharset_preservesUtf8Body() {
        String echoedRequest = postForm("application/x-www-form-urlencoded");

        assertThat(echoedRequest).contains("title=%C3%85%C3%84%C3%96");
    }

    @Test
    void formPost_withCharset_preservesUtf8Body() {
        String echoedRequest = postForm("application/x-www-form-urlencoded; charset=UTF-8");

        assertThat(echoedRequest).contains("title=%C3%85%C3%84%C3%96");
    }

    /** Posts a {@code title} of three non-ASCII letters, percent-encoded as UTF-8, and returns the echoed request. */
    private String postForm(String contentType) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(contentType));
        byte[] body = "title=%C3%85%C3%84%C3%96".getBytes(StandardCharsets.US_ASCII);
        HttpEntity<byte[]> entity = new HttpEntity<>(body, headers);

        ResponseEntity<String> response =
                testRestTemplate.exchange("/echo/form", HttpMethod.POST, entity, String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return response.getBody();
    }

    // --- ProxyExceptionFilter tests ---
    // Verify the gateway returns 502 instead of hanging or dumping a stack trace
    // when a backend service is unreachable.

    @Test
    void proxyError_returns502_whenBackendUnreachable() {
        ResponseEntity<String> response = testRestTemplate.getForEntity("/dead/test", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
    }

    @Test
    void proxyError_returns502_onPostToUnreachableBackend() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<String> entity = new HttpEntity<>("{\"key\":\"value\"}", headers);

        ResponseEntity<String> response =
                testRestTemplate.exchange("/dead/test", HttpMethod.POST, entity, String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
    }
}
