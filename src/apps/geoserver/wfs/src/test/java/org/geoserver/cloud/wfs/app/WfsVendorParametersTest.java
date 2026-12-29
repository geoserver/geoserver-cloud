/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */

package org.geoserver.cloud.wfs.app;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpStatus.OK;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.geoserver.cloud.geoserver.GeoServerApplication;
import org.geoserver.ows.AbstractDispatcherCallback;
import org.geoserver.ows.Request;
import org.geoserver.ows.util.KvpUtils;
import org.geoserver.platform.Operation;
import org.geotools.api.filter.FilterFactory;
import org.geotools.factory.CommonFactoryFinder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.client.RestTestClient;

/**
 * The WFS service parses the {@code env} and {@code viewParams} vendor parameters like a monolithic GeoServer does,
 * although their parsers are defined in {@code gs-wms}, which the WFS service does not load.
 */
@AutoConfigureRestTestClient
@SpringBootTest(
        classes = GeoServerApplication.class,
        webEnvironment = WebEnvironment.RANDOM_PORT,
        properties = {
            "spring.main.banner-mode=off",
            "spring.main.allow-bean-definition-overriding=true",
            // false by default since spring-boot 2.6.0, breaks GeoServer initialization
            "spring.main.allow-circular-references=true",
            "management.server.port="
        })
@ActiveProfiles(WfsApplication.SERVICE)
@Import(WfsVendorParametersTest.EnvCaptureConfiguration.class)
class WfsVendorParametersTest {

    static @TempDir Path datadir;

    /**
     * What {@code env('category')} and {@code env('appName')} returned when GeoServer dispatched the last operation, as
     * {@code ${category}} and {@code ${appName}} placeholders resolve them
     */
    static final AtomicReference<Map<String, Object>> dispatchedEnv = new AtomicReference<>();

    @DynamicPropertySource
    static void setUpDataDir(DynamicPropertyRegistry registry) {
        registry.add("geoserver.backend.data-directory.location", datadir::toAbsolutePath);
        registry.add("gwc.cache-directory", () -> datadir.resolve("gwc").toAbsolutePath());
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class EnvCaptureConfiguration {
        @Bean
        AbstractDispatcherCallback envCapturingCallback() {
            return new AbstractDispatcherCallback() {
                @Override
                public Operation operationDispatched(Request request, Operation operation) {
                    FilterFactory ff = CommonFactoryFinder.getFilterFactory();
                    Map<String, Object> values = new HashMap<>();
                    for (String name : List.of("category", "appName")) {
                        values.put(name, ff.function("env", ff.literal(name)).evaluate(null));
                    }
                    dispatchedEnv.set(values);
                    return operation;
                }
            };
        }
    }

    @Autowired
    private RestTestClient restClient;

    @Test
    void parsesEnvAndViewParams() {
        Map<String, Object> kvp = new HashMap<>();
        kvp.put("service", "WFS");
        kvp.put("version", "1.1.0");
        kvp.put("request", "GetFeature");
        kvp.put("env", "category:roads;appName:test");
        kvp.put("viewParams", "low:1;high:10");

        List<Throwable> errors = KvpUtils.parse(kvp);

        assertThat(errors).isEmpty();
        assertThat(kvp.get("env"))
                .isInstanceOf(Map.class)
                .asInstanceOf(InstanceOfAssertFactories.MAP)
                .containsEntry("category", "roads")
                .containsEntry("appName", "test");
        assertThat(kvp.get("viewParams")).isInstanceOf(List.class);
        @SuppressWarnings("unchecked")
        List<Map<String, String>> viewParams = (List<Map<String, String>>) kvp.get("viewParams");
        assertThat(viewParams).hasSize(1);
        assertThat(viewParams.get(0)).containsEntry("low", "1").containsEntry("high", "10");
    }

    @Test
    void envValuesReachTheEnvFunction() {
        dispatchedEnv.set(null);

        var response = restClient
                .get()
                .uri(builder -> builder.path("/wfs/ows")
                        .queryParam("service", "WFS")
                        .queryParam("version", "1.1.0")
                        .queryParam("request", "GetCapabilities")
                        .queryParam("env", "{env}")
                        .build("category:roads;appName:test"))
                .exchange()
                .returnResult(String.class);

        assertThat(response.getStatus()).isEqualTo(OK);
        assertThat(dispatchedEnv.get())
                .isNotNull()
                .containsEntry("category", "roads")
                .containsEntry("appName", "test");
    }
}
