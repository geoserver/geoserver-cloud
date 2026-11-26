/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.configuration.core.wms;

import org.geoserver.spring.config.annotations.TranspileXmlConfig;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/**
 * The URL mapping of the WMS endpoint, {@code /wms}.
 *
 * <p>It is kept apart from {@link WMSCoreConfiguration}: an application can need the WMS beans without answering WMS
 * requests, as the web UI does for its pages. The applications running WMS import both.
 *
 * @see WMSUrlMappingConfiguration_Generated
 * @since 3.0.3
 */
@Configuration(proxyBeanMethods = false)
@TranspileXmlConfig(
        locations = "jar:gs-wms-core.*!/applicationContext.xml",
        includes = "wmsURLMapping",
        publicAccess = true)
@Import(WMSUrlMappingConfiguration_Generated.class)
public class WMSUrlMappingConfiguration {}
