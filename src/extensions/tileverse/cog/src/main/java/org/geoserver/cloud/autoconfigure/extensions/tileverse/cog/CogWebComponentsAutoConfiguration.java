/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.cloud.autoconfigure.extensions.tileverse.cog;

import io.tileverse.geoserver.cog.config.CogWebConfiguration;
import javax.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.geoserver.cloud.autoconfigure.extensions.ConditionalOnGeoServerWebUI;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Import;

/**
 * Contributes the COG coverage store edit panel to the web admin interface while the extension is on.
 *
 * <p>Imports the plugin's {@link CogWebConfiguration} in the WebUI service alone, because it references gs-web-core
 * types. The service-side beans come from {@link CogAutoConfiguration} in every service.
 *
 * @since 2.28.7
 */
@AutoConfiguration
@ConditionalOnCog
@ConditionalOnGeoServerWebUI
@Import(CogWebConfiguration.class)
@Slf4j(topic = "org.geoserver.cloud.autoconfigure.extensions.tileverse.cog")
public class CogWebComponentsAutoConfiguration {

    @PostConstruct
    void log() {
        log.info("COG WebUI components installed");
    }
}
