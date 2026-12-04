/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.cloud.autoconfigure.extensions.tileverse.cog;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration properties for the COG plugin extension, bound to {@code geoserver.extension.tileverse.cog}.
 *
 * <p>The plugin has a single feature, the "COG" coverage store, hence a single switch:
 *
 * <pre>{@code
 * geoserver:
 *   extension:
 *     tileverse:
 *       cog:
 *         enabled: true
 * }</pre>
 *
 * <p>The same switch keys the {@code "[COG]"} entry of {@code geotools.data.filtering.raster-formats} in
 * {@code etc/geoserver/geoserver.yml}, which hides the SPI-discovered grid format when the extension is off.
 *
 * @since 2.28.7
 */
@ConfigurationProperties(prefix = CogConfigProperties.PREFIX)
public @Data class CogConfigProperties {

    /** Configuration prefix for the COG plugin properties */
    static final String PREFIX = "geoserver.extension.tileverse.cog";

    /** Whether the "COG" coverage store, its store-edit panel, and its supporting beans are on. */
    private boolean enabled = true;
}
