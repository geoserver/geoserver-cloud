/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */

package org.geoserver.cloud.gwc.app;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpStatus.METHOD_NOT_ALLOWED;
import static org.springframework.http.HttpStatus.OK;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.geoserver.cloud.geoserver.GeoServerApplication;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * End-to-end integration test for the GeoWebCache {@code DiskQuotaController} on the pgconfig backend with disk-quota
 * enabled.
 *
 * <p>Boots the combined application with the {@code gwc} role, the pgconfig backend pointing at a Postgres
 * testcontainer, and {@code gwc.disk-quota.enabled=true}, then drives the {@code /gwc/rest/diskquota} REST API to
 * verify the full GET/PUT round-trip works. Exercises:
 *
 * <ol>
 *   <li>Flyway runs the {@code V3_1_0__DiskQuota_Tables.sql} migration in the pgconfig schema.
 *   <li>{@code PgconfigDiskQuotaAutoConfiguration} wires a {@code JDBCQuotaStore} on the pgconfig DataSource and
 *       supplies the {@code DiskQuotaStoreProvider} bean.
 *   <li>{@code DiskQuotaMonitor} starts up (the BFPP gate leaves {@code GWC_DISKQUOTA_DISABLED} cleared) and the REST
 *       controller's PUT applies a new {@code DiskQuotaConfig} that subsequent GETs see.
 * </ol>
 *
 * <p>The upstream {@code DiskQuotaController} chooses XML vs JSON via {@code request.getPathInfo().contains("json")}.
 * Spring Boot 4's path handling strips the {@code .json} suffix before the request reaches the controller, so the
 * format check always picks XML; this test exercises the controller via the (working) XML representation.
 */
@SpringBootTest(
        classes = GeoServerApplication.class,
        webEnvironment = WebEnvironment.RANDOM_PORT,
        properties = {"geoserver.services=gwc"})
// the combined app defaults the data-directory backend on (self-contained, zero-config
// startup) under the "test" profile; the "pgconfigjndi" profile overrides that so only the
// pgconfig backend is active
@ActiveProfiles("pgconfigjndi")
@AutoConfigureRestTestClient
@Testcontainers(disabledWithoutDocker = true)
class DiskQuotaControllerPgconfigIT {

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:15");

    static @TempDir Path datadir;

    @Autowired
    private RestTestClient restClient;

    @Autowired
    private ApplicationContext context;

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) throws IOException {
        Path gwcdir = datadir.resolve("gwc");
        if (!Files.exists(gwcdir)) {
            Files.createDirectory(gwcdir);
        }
        registry.add("gwc.cache-directory", gwcdir::toAbsolutePath);
        registry.add("gwc.disk-quota.enabled", () -> "true");
        registry.add("pgconfig.host", postgres::getHost);
        registry.add("pgconfig.port", () -> postgres.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT));
        registry.add("pgconfig.database", postgres::getDatabaseName);
        registry.add("pgconfig.schema", () -> "pgconfigdiskquota");
        registry.add("pgconfig.username", postgres::getUsername);
        registry.add("pgconfig.password", postgres::getPassword);
    }

    /**
     * The disk-quota web-ui page ({@code diskQuotaMenuPage}, contributed by
     * {@code DiskQuotaAutoConfiguration.DisquotaWebUIAutoConfiguration}) requires the web UI service in addition to
     * disk-quota being enabled; the gwc role runs disk-quota without the web UI and must not register it.
     */
    @Test
    void diskQuotaWebUIBeanAbsentWithoutWebUi() {
        assertThat(context.containsBean("diskQuotaMenuPage")).isFalse();
    }

    @Test
    void getDefaultDiskQuotaConfig() {
        RestTestClient authed = adminClient();
        EntityExchangeResult<String> resp =
                authed.get().uri("/gwc/rest/diskquota").exchange().returnResult(String.class);
        assertThat(resp.getStatus()).as("body: %s", resp.getResponseBody()).isEqualTo(OK);
        String body = resp.getResponseBody();
        assertThat(body)
                .contains("<org.geowebcache.diskquota.DiskQuotaConfig>")
                .contains("<enabled>")
                .contains("<globalQuota>");
    }

    /**
     * Note the GET/PUT root-element asymmetry, which is upstream GeoWebCache behavior (reproducible on a vanilla
     * GeoServer): the PUT body uses the documented {@code gwcQuotaConfiguration} root (the controller parses it with
     * {@code ConfigLoader}'s aliased XStream), but the GET response serializes the bean by its class name
     * ({@code org.geowebcache.diskquota.DiskQuotaConfig}) because the GET path doesn't apply that alias.
     */
    @Test
    void putThenGetRoundTripsCustomConfig() {
        RestTestClient authed = adminClient();

        String payload =
                """
                <gwcQuotaConfiguration>
                  <enabled>true</enabled>
                  <cacheCleanUpFrequency>5</cacheCleanUpFrequency>
                  <cacheCleanUpUnits>SECONDS</cacheCleanUpUnits>
                  <maxConcurrentCleanUps>4</maxConcurrentCleanUps>
                  <globalExpirationPolicyName>LFU</globalExpirationPolicyName>
                </gwcQuotaConfiguration>
                """;

        EntityExchangeResult<String> putResp = putQuotaConfiguration(authed, payload);
        assertThat(putResp.getStatus().is2xxSuccessful())
                .as("PUT status: %s, body: %s", putResp.getStatus(), putResp.getResponseBody())
                .isTrue();

        EntityExchangeResult<String> getResp =
                authed.get().uri("/gwc/rest/diskquota").exchange().returnResult(String.class);
        assertThat(getResp.getStatus()).isEqualTo(OK);
        String body = getResp.getResponseBody();
        assertThat(body)
                .contains("<enabled>true</enabled>")
                .contains("<cacheCleanUpFrequency>5</cacheCleanUpFrequency>")
                .contains("<cacheCleanUpUnits>SECONDS</cacheCleanUpUnits>")
                .contains("<maxConcurrentCleanUps>4</maxConcurrentCleanUps>")
                .contains("<globalExpirationPolicyName>LFU</globalExpirationPolicyName>");
    }

    @Test
    void putGlobalQuotaRoundTrips() {
        RestTestClient authed = adminClient();

        // The PUT parser reads the Quota as <value>/<units> via the Quota converter; the GET serializes the Quota by
        // reflection (an <id>/<bytes> pair, no converter), so 750 MiB is read back as 786432000 bytes.
        String payload =
                """
                <gwcQuotaConfiguration>
                  <globalQuota>
                    <value>750</value>
                    <units>MiB</units>
                  </globalQuota>
                </gwcQuotaConfiguration>
                """;

        EntityExchangeResult<String> putResp = putQuotaConfiguration(authed, payload);
        assertThat(putResp.getStatus().is2xxSuccessful())
                .as("PUT status: %s, body: %s", putResp.getStatus(), putResp.getResponseBody())
                .isTrue();

        EntityExchangeResult<String> getResp =
                authed.get().uri("/gwc/rest/diskquota").exchange().returnResult(String.class);
        assertThat(getResp.getStatus()).isEqualTo(OK);
        assertThat(getResp.getResponseBody())
                .as("750 MiB should read back as 786432000 bytes")
                .contains("<bytes>" + (750L * 1024 * 1024) + "</bytes>");
    }

    @Test
    void postIsMethodNotAllowed() {
        RestTestClient authed = adminClient();
        EntityExchangeResult<String> resp =
                authed.post().uri("/gwc/rest/diskquota").exchange().returnResult(String.class);
        assertThat(resp.getStatus()).isEqualTo(METHOD_NOT_ALLOWED);
    }

    @Test
    void deleteIsMethodNotAllowed() {
        RestTestClient authed = adminClient();
        EntityExchangeResult<String> resp =
                authed.delete().uri("/gwc/rest/diskquota").exchange().returnResult(String.class);
        assertThat(resp.getStatus()).isEqualTo(METHOD_NOT_ALLOWED);
    }

    @Test
    void getWithoutCredentialsIsRejected() {
        EntityExchangeResult<String> resp =
                restClient.get().uri("/gwc/rest/diskquota").exchange().returnResult(String.class);
        assertThat(resp.getStatus().value())
                .as("unauthenticated status: %s", resp.getStatus())
                .isIn(401, 403);
    }

    private RestTestClient adminClient() {
        return restClient
                .mutate()
                .defaultHeaders(headers -> headers.setBasicAuth("admin", "geoserver"))
                .build();
    }

    private static EntityExchangeResult<String> putQuotaConfiguration(RestTestClient client, String payload) {
        return client.put()
                .uri("/gwc/rest/diskquota")
                .contentType(MediaType.APPLICATION_XML)
                .body(payload)
                .exchange()
                .returnResult(String.class);
    }
}
