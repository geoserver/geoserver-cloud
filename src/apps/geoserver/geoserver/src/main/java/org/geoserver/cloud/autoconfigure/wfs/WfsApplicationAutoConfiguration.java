/* (c) 2020 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */

package org.geoserver.cloud.autoconfigure.wfs;

import org.geoserver.cloud.autoconfigure.core.GeoServerMainAutoConfiguration;
import org.geoserver.cloud.autoconfigure.extensions.ConditionalOnGeoServerWFS;
import org.geoserver.cloud.autoconfigure.wms.WmsApplicationAutoConfiguration;
import org.geoserver.configuration.core.main.OWSUrlMappingConfiguration;
import org.geoserver.configuration.core.wfs.WFS1xConfiguration;
import org.geoserver.configuration.core.wfs.WFS2xConfiguration;
import org.geoserver.configuration.core.wfs.WFSCoreConfiguration;
import org.geoserver.configuration.core.wfs.WFSUrlMappingConfiguration;
import org.geoserver.ows.kvp.FormatOptionsKvpParser;
import org.geoserver.ows.kvp.ViewParamsKvpParser;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

/**
 * @see WFSCoreConfiguration
 * @see WFS1xConfiguration
 * @see WFS2xConfiguration
 * @see WFSUrlMappingConfiguration
 * @see OWSUrlMappingConfiguration
 */
@AutoConfiguration(after = {GeoServerMainAutoConfiguration.class, WmsApplicationAutoConfiguration.class})
@SuppressWarnings("java:S1118") // Suppress SonarLint warning, constructor needs to be public
@ConditionalOnGeoServerWFS
@Import({
    WFSCoreConfiguration.class,
    WFS1xConfiguration.class,
    WFS2xConfiguration.class,
    WFSUrlMappingConfiguration.class,
    OWSUrlMappingConfiguration.class
})
public class WfsApplicationAutoConfiguration {

    /**
     * Parses the {@code env} vendor parameter. GeoServer defines this parser in {@code gs-wms}, which a WFS-only
     * service does not load. Without it, {@code EnviromentInjectionCallback} ignores {@code env}, and {@code ${...}}
     * placeholders, for example in the session startup SQL of a JDBC store, fall back to their defaults on WFS requests
     * where a monolithic GeoServer resolves them.
     */
    @Bean(name = "wmsEnviromentKvpParser")
    @ConditionalOnMissingBean(name = "wmsEnviromentKvpParser")
    @SuppressWarnings("java:S6830") // bean name matches gs-wms
    FormatOptionsKvpParser wmsEnviromentKvpParser() {
        return new FormatOptionsKvpParser("env");
    }

    /**
     * Parses the {@code viewParams} vendor parameter for SQL views. GeoServer defines this parser in {@code gs-wms};
     * without it {@code GetFeatureKvpRequestReader} receives the raw string instead of a list of maps.
     */
    @Bean(name = "wmsSqlViewKvpParser")
    @ConditionalOnMissingBean(name = "wmsSqlViewKvpParser")
    @SuppressWarnings("java:S6830") // bean name matches gs-wms
    ViewParamsKvpParser wmsSqlViewKvpParser() {
        return new ViewParamsKvpParser();
    }
}
