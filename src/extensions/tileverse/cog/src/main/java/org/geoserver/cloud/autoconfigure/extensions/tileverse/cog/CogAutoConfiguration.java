/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.cloud.autoconfigure.extensions.tileverse.cog;

import io.tileverse.geoserver.cog.config.CogCachesConfiguration;
import io.tileverse.geoserver.cog.config.CogConfiguration;
import io.tileverse.geotools.cog.CogFormat;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.geoserver.cloud.autoconfigure.extensions.ConditionalOnGeoServer;
import org.geoserver.platform.ModuleStatus;
import org.geoserver.platform.ModuleStatusImpl;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/**
 * Auto-configuration for the COG plugin extension: binds {@link CogConfigProperties} and, in every GeoServer service,
 * registers the plugin's service-side beans or a module status reporting the plugin disabled.
 *
 * <p>When the extension is on, {@code Enabled} imports the plugin's {@link CogConfiguration} and
 * {@link CogCachesConfiguration}. The first provides the reader-input converter and the encrypted-fields provider,
 * needed by the services opening coverage readers or saving stores, plus the plugin's own
 * {@code tileverseCogModuleStatus}. The second clears the caches of the COG reader when GeoServer resets, in each
 * service and not only in the WebUI. When off, {@code Disabled} registers a {@code tileverseCogModuleStatus} of its own
 * reporting disabled: a switched-off plugin shows up as disabled instead of vanishing from the modules list. The
 * store-edit panel is auto-configured separately by {@link CogWebComponentsAutoConfiguration}.
 *
 * <p>The SPI-discovered "COG" grid format itself is hidden through the {@code geotools.data.filtering.raster-formats}
 * configuration, keyed to the same switch in {@code etc/geoserver/geoserver.yml}.
 *
 * @since 3.1.0
 */
@AutoConfiguration
@ConditionalOnGeoServer
@ConditionalOnClass(CogFormat.class)
@EnableConfigurationProperties(CogConfigProperties.class)
@Import({CogAutoConfiguration.Enabled.class, CogAutoConfiguration.Disabled.class})
@Slf4j(topic = "org.geoserver.cloud.autoconfigure.extensions.tileverse.cog")
@SuppressWarnings("java:S1118") // Suppress SonarLint warning, constructor needs to be public
public class CogAutoConfiguration {

    static final String MODULE = "tileverse-geoserver-cog";
    static final String NAME = "COG Coverage Store";

    /** Registers the plugin's service-side beans and its caches reset while the extension is on. */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnCog
    @Import({CogConfiguration.class, CogCachesConfiguration.class})
    static class Enabled {

        @PostConstruct
        void log() {
            log.info("COG extension enabled");
        }
    }

    /** Keeps the plugin listed, as disabled, while the extension is off. */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(prefix = CogConfigProperties.PREFIX, name = "enabled", havingValue = "false")
    static class Disabled {

        @Bean
        ModuleStatusImpl tileverseCogModuleStatus() {
            ModuleStatusImpl status = new ModuleStatusImpl();
            status.setModule(MODULE);
            status.setName(NAME);
            status.setCategory(ModuleStatus.Category.COMMUNITY);
            status.setAvailable(true);
            status.setEnabled(false);
            log.info("COG extension disabled");
            return status;
        }
    }
}
