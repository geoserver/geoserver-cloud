/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */

package org.geoserver.cloud.autoconfigure.context;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.util.Base64;
import java.util.List;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.core5.http.io.entity.EntityUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.core.io.support.SpringFactoriesLoader;

class BrotliNativeLibraryInitializerTest {

    private static final String TEXT = "Decoded by the HTTP client";

    // TEXT compressed with the brotli command line tool
    private static final String BROTLI_TEXT = "HxkA+I2Ubt6qBiESK1NkecmIJKLkBaCglBs9mUg=";

    private final WebApplicationContextRunner runner =
            new WebApplicationContextRunner().withInitializer(new BrotliNativeLibraryInitializer());

    private HttpServer server;

    @BeforeEach
    void startServer() throws IOException {
        InetSocketAddress address = new InetSocketAddress(InetAddress.getLoopbackAddress(), 0);
        server = HttpServer.create(address, 0);
        server.createContext("/", this::answerWithBrotli);
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void brotliResponseDecoded() {
        runner.run(context -> assertThat(get()).isEqualTo(TEXT));
    }

    @Test
    void registeredInSpringFactories() {
        SpringFactoriesLoader loader = SpringFactoriesLoader.forDefaultResourceLocation();
        List<ApplicationContextInitializer> initializers = loader.load(ApplicationContextInitializer.class);
        assertThat(initializers).hasAtLeastOneElementOfType(BrotliNativeLibraryInitializer.class);
    }

    private String get() throws IOException {
        InetSocketAddress address = server.getAddress();
        String host = address.getAddress().getHostAddress();
        URI uri = URI.create("http://%s:%d/".formatted(host, address.getPort()));
        try (CloseableHttpClient client = HttpClients.createDefault()) {
            return client.execute(new HttpGet(uri), response -> EntityUtils.toString(response.getEntity()));
        }
    }

    private void answerWithBrotli(HttpExchange exchange) throws IOException {
        byte[] body = Base64.getDecoder().decode(BROTLI_TEXT);
        exchange.getResponseHeaders().add("Content-Type", "text/plain");
        exchange.getResponseHeaders().add("Content-Encoding", "br");
        exchange.sendResponseHeaders(200, body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }
}
