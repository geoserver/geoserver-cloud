/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.configuration.core.main;

import org.geoserver.spring.config.annotations.ComponentScanStrategy;
import org.geoserver.spring.config.annotations.TranspileXmlConfig;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/**
 * The URL mapping of the {@code /ows} endpoint, shared by the OWS services.
 *
 * <p>It is kept apart from {@link GeoServerMainConfiguration}: an application running no OWS service has no
 * {@code /ows} endpoint. The applications running WMS, WFS, WCS or WPS import it.
 *
 * @see OWSUrlMappingConfiguration_Generated
 * @since 3.0.3
 */
@Configuration(proxyBeanMethods = false)
@TranspileXmlConfig(
        locations = "jar:gs-main-.*!/applicationContext.xml",
        componentScanStrategy = ComponentScanStrategy.IGNORE,
        includes = "dispatcherMapping",
        publicAccess = true)
@Import(OWSUrlMappingConfiguration_Generated.class)
public class OWSUrlMappingConfiguration {}
