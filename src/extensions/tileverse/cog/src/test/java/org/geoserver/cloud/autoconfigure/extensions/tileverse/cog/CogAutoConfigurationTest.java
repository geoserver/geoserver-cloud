/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.cloud.autoconfigure.extensions.tileverse.cog;

import static org.assertj.core.api.Assertions.assertThat;

import io.tileverse.geoserver.cog.CogCoverageReaderInputObjectConverter;
import io.tileverse.geoserver.cog.CogEncryptedFieldsProvider;
import io.tileverse.geotools.cog.CogFormat;
import org.geoserver.config.impl.GeoServerLifecycleHandler;
import org.geoserver.platform.ModuleStatus;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** Test suite for {@link CogAutoConfiguration} */
class CogAutoConfigurationTest {

    private static final String PREFIX = "geoserver.extension.tileverse.cog";
    private static final String CONVERTER = "tileverseCogCoverageReaderInputObjectConverter";
    private static final String ENCRYPTED_FIELDS = "tileverseCogEncryptedFieldsProvider";
    private static final String STATUS = "tileverseCogModuleStatus";
    private static final String CACHES_RESET = "tileverseCogCachesReset";

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(CogAutoConfiguration.class));

    @Test
    void propertiesDefaultToEnabled() {
        contextRunner.run(context -> {
            assertThat(context).hasNotFailed().hasSingleBean(CogConfigProperties.class);
            CogConfigProperties config = context.getBean(CogConfigProperties.class);
            assertThat(config.isEnabled()).isTrue();
        });
    }

    @Test
    void serviceBeansPresentByDefault() {
        contextRunner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(CONVERTER)).isInstanceOf(CogCoverageReaderInputObjectConverter.class);
            assertThat(context.getBean(ENCRYPTED_FIELDS)).isInstanceOf(CogEncryptedFieldsProvider.class);
            assertModuleStatusEnabled(context, true);
        });
    }

    @Test
    void serviceBeansAbsentWhenDisabled() {
        contextRunner.withPropertyValues(PREFIX + ".enabled=false").run(context -> {
            assertThat(context).hasNotFailed().doesNotHaveBean(CONVERTER).doesNotHaveBean(ENCRYPTED_FIELDS);
            assertModuleStatusEnabled(context, false);
        });
    }

    @Test
    void registersTheCachesReset() {
        contextRunner.run(context -> {
            assertThat(context).hasNotFailed().hasSingleBean(GeoServerLifecycleHandler.class);
            assertThat(context.getBean(CACHES_RESET)).isInstanceOf(GeoServerLifecycleHandler.class);
        });
    }

    @Test
    void noCachesResetWhenDisabled() {
        contextRunner
                .withPropertyValues(PREFIX + ".enabled=false")
                .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(GeoServerLifecycleHandler.class));
    }

    @Test
    void backsOffWithoutCogClasses() {
        contextRunner.withClassLoader(new FilteredClassLoader(CogFormat.class)).run(context -> assertThat(context)
                .hasNotFailed()
                .doesNotHaveBean(CogConfigProperties.class)
                .doesNotHaveBean(CONVERTER)
                .doesNotHaveBean(ENCRYPTED_FIELDS)
                .doesNotHaveBean(CACHES_RESET)
                .doesNotHaveBean(STATUS));
    }

    private void assertModuleStatusEnabled(AssertableApplicationContext context, boolean enabled) {
        assertThat(context).hasSingleBean(ModuleStatus.class);
        assertThat(context)
                .getBean(STATUS, ModuleStatus.class)
                .hasFieldOrPropertyWithValue("module", "tileverse-geoserver-cog")
                .hasFieldOrPropertyWithValue("name", "COG Coverage Store")
                .hasFieldOrPropertyWithValue("available", true)
                .hasFieldOrPropertyWithValue("enabled", enabled);
    }
}
