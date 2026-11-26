/* (c) 2022 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */

package org.geoserver.cloud.autoconfigure.gwc;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.geoserver.cloud.autoconfigure.extensions.ConditionalOnGeoServerGWC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

/**
 * Conditionals:
 *
 * <ul>
 *   <li>{@link ConditionalOnGeoWebCacheEnabled GeoWebCache is enabled}
 *   <li>The running instance serves the gwc role. The other roles hosting GeoWebCache (wms, webui, restconfig) do not
 *       answer at {@code /gwc/rest}
 *   <li>The {@literal gs-gwc-rest} jar is in the classpath
 *   <li>{@literal gwc.rest-config=true}
 * </ul>
 */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.METHOD, ElementType.TYPE})
@Documented
@ConditionalOnGeoWebCacheEnabled
@ConditionalOnGeoServerGWC
@ConditionalOnClass(name = "org.geowebcache.rest.controller.GWCController")
@ConditionalOnProperty(
        name = GeoWebCacheConfigurationProperties.RESTCONFIG_ENABLED,
        havingValue = "true",
        matchIfMissing = false)
public @interface ConditionalOnGeoWebCacheRestConfigEnabled {}
