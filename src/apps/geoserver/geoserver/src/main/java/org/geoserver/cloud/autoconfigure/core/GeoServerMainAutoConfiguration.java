/* (c) 2020 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */

package org.geoserver.cloud.autoconfigure.core;

import org.geoserver.cloud.autoconfigure.catalog.backend.core.GeoServerBackendAutoConfiguration;
import org.geoserver.configuration.core.main.GeoServerMainConfiguration;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;

/**
 * Autoconfiguration for GeoServer's main module on servlet/webmvc applications
 *
 * @see GeoServerMainConfiguration
 */
@AutoConfiguration(after = GeoServerBackendAutoConfiguration.class)
@SuppressWarnings("java:S1118") // Suppress SonarLint warning, constructor needs to be public
@Import({GeoServerMainConfiguration.class})
public class GeoServerMainAutoConfiguration {

    /** Rejects the requests for OWS services not enabled in this application. */
    @Bean
    EnabledServicesDispatcherCallback enabledServicesDispatcherCallback(Environment environment) {
        return new EnabledServicesDispatcherCallback(environment);
    }
}
