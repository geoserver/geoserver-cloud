/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.configuration.core.wcs;

import org.geoserver.spring.config.annotations.TranspileXmlConfig;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/**
 * The URL mapping of the WCS endpoint, {@code /wcs}.
 *
 * <p>It is kept apart from {@link WCSCoreConfiguration}: an application can need the WCS beans without answering WCS
 * requests, as the web UI does for its pages. The applications running WCS import both.
 *
 * @see WCSUrlMappingConfiguration_Generated
 * @since 3.0.3
 */
@Configuration(proxyBeanMethods = false)
@TranspileXmlConfig(
        locations = "jar:gs-wcs-.*!/applicationContext.xml",
        includes = "wcsURLMapping",
        publicAccess = true)
@Import(WCSUrlMappingConfiguration_Generated.class)
public class WCSUrlMappingConfiguration {}
