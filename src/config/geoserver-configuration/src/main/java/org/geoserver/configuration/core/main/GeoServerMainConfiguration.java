/* (c) 2020 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */

package org.geoserver.configuration.core.main;

import org.geoserver.spring.config.annotations.ComponentScanStrategy;
import org.geoserver.spring.config.annotations.TranspileXmlConfig;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/**
 * Configuration for GeoServer's main module
 *
 * <p>Loads bean definitions from {@code jar:gs-main-.*!/applicationContext.xml}, excluding the ones that shall be
 * provided by the enabled {@code GeoServerBackendConfigurer}, as defined in {@code gs-cloud-catalog-backend-starter}.
 *
 * @see GeoServerMainConfiguration_Generated
 * @see GeoServerMainConfiguration_Generated.ComponentScannedBeans
 */
@Configuration(proxyBeanMethods = false)
@TranspileXmlConfig(
        locations = "jar:gs-main-.*!/applicationContext.xml",
        componentScanStrategy = ComponentScanStrategy.GENERATE,
        excludes = {
            // Beans overridden by GeoServerBackendConfigurer (from gs-cloud-catalog-backend-starter)
            "rawCatalog", // provided by GeoServerBackendConfigurer#rawCatalog
            "accessRulesDao", // provided by GeoServerBackendConfigurer#accessRulesDao
            "catalogFacade", // provided by GeoServerBackendConfigurer#catalogFacade
            "dataDirectory", // provided by GeoServerBackendConfigurer#dataDirectory
            "extensions", // provided by CoreBackendConfiguration#extensions
            "geoServer", // provided by GeoServerBackendConfigurer#geoServer
            "geoserverFacade", // provided by GeoServerBackendConfigurer#geoserverFacade
            "geoServerLoader", // provided by GeoServerBackendConfigurer#geoServerLoader
            "geoServerSecurityManager", // provided by GeoServerBackendConfigurer#geoServerSecurityManager
            "resourceLoader", // provided by GeoServerBackendConfigurer#resourceLoader
            "dataDirectoryResourceStore", // provided by datadir catalog backend when enabled
            "resourceStore", // provided by CoreBackendConfiguration#resourceStore
            "resourceStoreImpl", // provided by GeoServerBackendConfigurer#resourceStoreImpl
            "xstreamPersisterFactory", // provided by GeoServerBackendConfigurer#xstreamPersisterFactory
            "loggingInitializer", // overridden for cloud-specific logging configuration
            "configurationLock", // overridden for distributed configuration management
            "layerGroupContainmentCache", // overridden for distributed caching

            // Beans unused in geoserver-cloud - proxying handled by Spring Boot's ForwardedHeaderFilter
            // via server.request.header.forwarded.strategy=framework config property
            "proxyfierHeaderCollector", // unused - Spring Boot handles forwarded headers
            "proxyfierHeaderTransfer", // unused - Spring Boot handles forwarded headers
            "proxyfier", // unused - Spring Boot handles forwarded headers

            // Beans unused in geoserver-cloud - lock providers handled differently
            "nullLockProvider",
            "fileLockProvider", // unused - cloud uses distributed locking mechanisms
            "lockProvider", // GlobalLockProvider provided by CoreBackendConfiguration
            "memoryLockProvider", // unused - cloud uses distributed locking mechanisms
            "lockProviderInitializer",

            // GeoServer Cloud uses org.geoserver.platform.config.UpdateSequence instead
            "updateSequenceListener", // package-private class org.geoserver.config.UpdateSequenceListener

            // The /ows endpoint, provided by OWSUrlMappingConfiguration to the applications running an OWS service
            "dispatcherMapping",
        })
@Import(GeoServerMainConfiguration_Generated.class)
public class GeoServerMainConfiguration {}
