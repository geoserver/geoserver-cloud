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
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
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
@AutoConfigureRestTestClient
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
    RestTestClient restClient;

    // --- StripBasePath tests ---

    @Test
    void stripBasePath_stripsPrefix() {
        EntityExchangeResult<String> response = restClient
                .get()
                .uri("/geoserver/cloud/ows?service=wfs")
                .exchange()
                .returnResult(String.class);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.OK);
        String body = response.getResponseBody();
        assertThat(body).contains("GET /ows?service=wfs").doesNotContain("/geoserver/cloud/ows");
    }

    @Test
    void stripBasePath_deepPath() {
        EntityExchangeResult<String> response =
                restClient.get().uri("/geoserver/cloud/wms/reflect").exchange().returnResult(String.class);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.OK);
        String body = response.getResponseBody();
        assertThat(body).contains("GET /wms/reflect").doesNotContain("/geoserver/cloud/wms");
    }

    // Regression tests for #693: a bare '=' inside a query value (CQL_FILTER=a=1, viewparams=a:b=c) made the
    // upstream stripPrefix rebuild of the URI throw, and the gateway answered 500 to a request the service accepts.

    @Test
    void stripBasePath_keepsBareEqualsSignInQuery() {
        EntityExchangeResult<String> response = getVerbatim("/geoserver/cloud/ows?CQL_FILTER=1=1");

        assertThat(response.getStatus()).isEqualTo(HttpStatus.OK);
        assertThat(decodedRequestLine(response.getResponseBody())).isEqualTo("GET /ows?CQL_FILTER=1=1 HTTP/1.1");
        assertThat(response.getResponseBody()).contains("X-Forwarded-Prefix: /geoserver/cloud");
    }

    @Test
    void stripBasePath_keepsPercentEncodedQuery() {
        EntityExchangeResult<String> response = getVerbatim("/geoserver/cloud/ows?layers=a%3Db%20c");

        assertThat(response.getStatus()).isEqualTo(HttpStatus.OK);
        assertThat(decodedRequestLine(response.getResponseBody())).isEqualTo("GET /ows?layers=a=b c HTTP/1.1");
    }

    /** Sends the path and query exactly as given, bypassing the URI template encoding of the String overloads. */
    private EntityExchangeResult<String> getVerbatim(String pathAndQuery) {
        URI uri = URI.create(pathAndQuery);
        return restClient.get().uri(uri).exchange().returnResult(String.class);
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
        EntityExchangeResult<String> response =
                restClient.get().uri("/echo/test").exchange().returnResult(String.class);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.OK);
        HttpHeaders headers = response.getResponseHeaders();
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
        EntityExchangeResult<String> response =
                restClient.get().uri("/echo/test").exchange().returnResult(String.class);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.OK);
        assertThat(echoedHeader(response.getResponseBody(), "X-Request-ID")).isNotBlank();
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
        EntityExchangeResult<String> response =
                restClient.get().uri("/echo/test").exchange().returnResult(String.class);

        assertThat(echoedHeader(response.getResponseBody(), "X-Forwarded-For")).isEqualTo("127.0.0.1");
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
        RestTestClient trustedRestClient;

        @Test
        void clientAddress_fromForwardedFor() {
            String echoedRequest = getEchoWithHeaders(trustedRestClient, Map.of("X-Forwarded-For", "6.6.6.6"));

            assertThat(echoedHeader(echoedRequest, "X-Forwarded-For")).isEqualTo("6.6.6.6");
        }

        @Test
        void requestId_fromProxy() {
            String echoedRequest = getEchoWithHeaders(trustedRestClient, Map.of("X-Request-ID", "proxy-request-id"));

            assertThat(echoedHeader(echoedRequest, "X-Request-ID")).isEqualTo("proxy-request-id");
        }
    }

    private String getEchoWithHeaders(Map<String, String> headers) {
        return getEchoWithHeaders(restClient, headers);
    }

    private static String getEchoWithHeaders(RestTestClient client, Map<String, String> headers) {
        EntityExchangeResult<String> response = client.get()
                .uri("/echo/test")
                .headers(requestHeaders -> requestHeaders.setAll(headers))
                .exchange()
                .returnResult(String.class);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.OK);
        return response.getResponseBody();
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
        EntityExchangeResult<String> response = restClient
                .options()
                .uri("/echo/test")
                .header("Origin", "https://allowed.example.com")
                .header("Access-Control-Request-Method", "GET")
                .exchange()
                .returnResult(String.class);

        assertThat(response.getResponseHeaders().getFirst("Access-Control-Allow-Origin"))
                .isEqualTo("https://allowed.example.com");
    }

    @Test
    void cors_simpleRequest_allowed() {
        EntityExchangeResult<String> response = restClient
                .get()
                .uri("/echo/test")
                .header("Origin", "https://allowed.example.com")
                .exchange()
                .returnResult(String.class);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.OK);
        assertThat(response.getResponseHeaders().getFirst("Access-Control-Allow-Origin"))
                .isEqualTo("https://allowed.example.com");
    }

    @Test
    void cors_disallowedOrigin() {
        EntityExchangeResult<String> response = restClient
                .get()
                .uri("/echo/test")
                .header("Origin", "https://evil.example.com")
                .exchange()
                .returnResult(String.class);

        assertThat(response.getResponseHeaders().getFirst("Access-Control-Allow-Origin"))
                .isNull();
    }

    // --- Content-Type preservation tests ---
    // Regression tests: the gateway must not alter Content-Type headers when proxying requests.
    // Spring Boot's CharacterEncodingFilter (HttpEncodingAutoConfiguration) appends ';charset=UTF-8'
    // to all Content-Type headers, which breaks downstream services that rely on exact media type
    // matching (e.g. GeoServer's CoverageStoreFileController rejects 'application/zip;charset=UTF-8').

    @Test
    void contentType_applicationZip_preservedOnPut() {
        EntityExchangeResult<String> response = restClient
                .put()
                .uri("/echo/test")
                .contentType(MediaType.parseMediaType("application/zip"))
                .body(new byte[] {0x50, 0x4b, 0x03, 0x04})
                .exchange()
                .returnResult(String.class);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.OK);
        String echoedRequest = response.getResponseBody();
        assertThat(echoedRequest).contains("Content-Type: application/zip").doesNotContain("charset");
    }

    @Test
    void contentType_applicationZip_preservedOnPost() {
        EntityExchangeResult<String> response = restClient
                .post()
                .uri("/echo/test")
                .contentType(MediaType.parseMediaType("application/zip"))
                .body(new byte[] {0x50, 0x4b, 0x03, 0x04})
                .exchange()
                .returnResult(String.class);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.OK);
        String echoedRequest = response.getResponseBody();
        assertThat(echoedRequest).contains("Content-Type: application/zip").doesNotContain("charset");
    }

    @Test
    void contentType_textPlain_preservedOnPost() {
        EntityExchangeResult<String> response = restClient
                .post()
                .uri("/echo/test")
                .contentType(MediaType.TEXT_PLAIN)
                .body("/opt/data/file.tif")
                .exchange()
                .returnResult(String.class);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.OK);
        String echoedRequest = response.getResponseBody();
        assertThat(echoedRequest).contains("Content-Type: text/plain").doesNotContain("charset");
    }

    @Test
    void contentType_applicationJson_preservedOnPut() {
        EntityExchangeResult<String> response = restClient
                .put()
                .uri("/echo/test")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"key\":\"value\"}")
                .exchange()
                .returnResult(String.class);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.OK);
        String echoedRequest = response.getResponseBody();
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
        EntityExchangeResult<String> response =
                restClient.get().uri("/services/topp/ows").exchange().returnResult(String.class);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.OK);
        assertThat(response.getResponseHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_XML);
        assertThat(response.getResponseHeaders().getFirst("X-Content-Type-Options"))
                .isEqualTo("nosniff");
        assertThat(response.getResponseBody()).contains("ExceptionReport").contains("No service: ( OWS )");
    }

    @Test
    void owsRouting_otherPaths() {
        EntityExchangeResult<String> response =
                restClient.get().uri("/services/web/").exchange().returnResult(String.class);

        assertThat(echoedHeader(response.getResponseBody(), "X-Test-Route")).isEqualTo("webui");
    }

    /** Posts the body to the path and returns the request echoed by the backend. */
    private String postToOws(String path, String contentType, String body) {
        EntityExchangeResult<String> response = restClient
                .post()
                .uri(path)
                .contentType(MediaType.parseMediaType(contentType))
                .body(body.getBytes(StandardCharsets.UTF_8))
                .exchange()
                .returnResult(String.class);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.OK);
        return response.getResponseBody().strip();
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
        byte[] body = "title=%C3%85%C3%84%C3%96".getBytes(StandardCharsets.US_ASCII);

        EntityExchangeResult<String> response = restClient
                .post()
                .uri("/echo/form")
                .contentType(MediaType.parseMediaType(contentType))
                .body(body)
                .exchange()
                .returnResult(String.class);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.OK);
        return response.getResponseBody();
    }

    // --- ProxyExceptionFilter tests ---
    // Verify the gateway returns 502 instead of hanging or dumping a stack trace
    // when a backend service is unreachable.

    @Test
    void proxyError_returns502_whenBackendUnreachable() {
        EntityExchangeResult<String> response =
                restClient.get().uri("/dead/test").exchange().returnResult(String.class);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
    }

    @Test
    void proxyError_returns502_onPostToUnreachableBackend() {
        EntityExchangeResult<String> response = restClient
                .post()
                .uri("/dead/test")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"key\":\"value\"}")
                .exchange()
                .returnResult(String.class);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
    }
}
