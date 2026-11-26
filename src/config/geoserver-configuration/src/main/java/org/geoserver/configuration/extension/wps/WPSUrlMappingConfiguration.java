/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.configuration.extension.wps;

import org.geoserver.spring.config.annotations.TranspileXmlConfig;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/**
 * The URL mapping of the WPS endpoint, {@code /wps}.
 *
 * <p>It is kept apart from {@link WPSCoreConfiguration}: an application can need the WPS beans without answering WPS
 * requests, as the web UI does for its pages. The applications running WPS import both.
 *
 * @see WPSUrlMappingConfiguration_Generated
 * @since 3.0.3
 */
@Configuration(proxyBeanMethods = false)
@TranspileXmlConfig(
        locations = "jar:gs-wps-.*!/applicationContext.xml",
        includes = "wpsURLMapping",
        publicAccess = true)
@Import(WPSUrlMappingConfiguration_Generated.class)
public class WPSUrlMappingConfiguration {}
