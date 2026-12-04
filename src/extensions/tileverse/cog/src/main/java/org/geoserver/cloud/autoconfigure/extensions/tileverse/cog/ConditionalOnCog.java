/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.cloud.autoconfigure.extensions.tileverse.cog;

import io.tileverse.geotools.cog.CogFormat;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.geoserver.cloud.autoconfigure.extensions.ConditionalOnGeoServer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

/**
 * Conditional for the COG plugin extension: the application is a GeoServer service, the plugin's {@link CogFormat} is
 * on the classpath, and {@code geoserver.extension.tileverse.cog.enabled} is {@code true} (the default).
 *
 * @since 2.28.7
 */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.METHOD, ElementType.TYPE})
@Documented
@Inherited
@ConditionalOnGeoServer
@ConditionalOnClass(CogFormat.class)
@ConditionalOnProperty(
        prefix = CogConfigProperties.PREFIX,
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true)
public @interface ConditionalOnCog {}
