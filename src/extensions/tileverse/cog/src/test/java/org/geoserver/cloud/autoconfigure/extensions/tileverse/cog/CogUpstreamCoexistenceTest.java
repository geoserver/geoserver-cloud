/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.cloud.autoconfigure.extensions.tileverse.cog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import org.geoserver.catalog.Catalog;
import org.geoserver.catalog.CoverageReaderInputObjectConverter;
import org.geoserver.cloud.autoconfigure.cog.COGAutoConfiguration;
import org.geoserver.security.password.EncryptedFieldsProvider;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * GeoServer's own gs-cog community module and the tileverse COG plugin load side by side in every service. Both
 * contribute an encrypted-fields provider and a reader-input converter; with bean definition overriding disabled, a
 * shared bean name would fail this context outright, and with it enabled (the cloud default) one definition would
 * silently replace the other.
 */
class CogUpstreamCoexistenceTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withAllowBeanDefinitionOverriding(false)
            .withBean("catalog", Catalog.class, () -> mock(Catalog.class))
            .withConfiguration(AutoConfigurations.of(COGAutoConfiguration.class, CogAutoConfiguration.class));

    @Test
    void bothModulesRegisterTheirOwnBeans() {
        contextRunner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBeansOfType(EncryptedFieldsProvider.class))
                    .containsOnlyKeys("cogEncryptedFieldsProvider", "tileverseCogEncryptedFieldsProvider");
            assertThat(context.getBeansOfType(CoverageReaderInputObjectConverter.class))
                    .containsOnlyKeys(
                            "coverageReaderInputObjectCogConverter", "tileverseCogCoverageReaderInputObjectConverter");
            assertThat(context).hasBean("cogCoreExtension").hasBean("tileverseCogModuleStatus");
        });
    }
}
