/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.configuration.core.wfs;

import org.geoserver.spring.config.annotations.TranspileXmlConfig;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/**
 * The URL mapping of the WFS endpoint, {@code /wfs}.
 *
 * <p>It is kept apart from {@link WFSCoreConfiguration}: an application can need the WFS beans without answering WFS
 * requests, as the web UI does for its pages. The applications running WFS import both.
 *
 * @see WFSUrlMappingConfiguration_Generated
 * @since 3.0.3
 */
@Configuration(proxyBeanMethods = false)
@TranspileXmlConfig(
        locations = "jar:gs-wfs-.*!/applicationContext.xml",
        includes = "wfsURLMapping",
        publicAccess = true)
@Import(WFSUrlMappingConfiguration_Generated.class)
public class WFSUrlMappingConfiguration {}
