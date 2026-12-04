/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.cloud.autoconfigure.extensions.tileverse.cog;

import io.tileverse.geoserver.cog.config.CogMigrationConfiguration;
import io.tileverse.geoserver.cog.config.CogWebConfiguration;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.geoserver.cloud.autoconfigure.extensions.ConditionalOnGeoServerWebUI;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Import;

/**
 * Contributes the COG pages of the web admin interface while the extension is on: the coverage store edit panel, and
 * the migration of community COG stores on the store migration page of the Tools menu.
 *
 * <p>Imports the plugin's {@link CogWebConfiguration} and {@link CogMigrationConfiguration} in the WebUI service alone,
 * because both reference gs-web-core types. The service-side beans come from {@link CogAutoConfiguration} in every
 * service.
 *
 * @since 3.1.0
 */
@AutoConfiguration
@ConditionalOnCog
@ConditionalOnGeoServerWebUI
@Import({CogWebConfiguration.class, CogMigrationConfiguration.class})
@Slf4j(topic = "org.geoserver.cloud.autoconfigure.extensions.tileverse.cog")
public class CogWebComponentsAutoConfiguration {

    @PostConstruct
    void log() {
        log.info("COG WebUI components installed");
    }
}
