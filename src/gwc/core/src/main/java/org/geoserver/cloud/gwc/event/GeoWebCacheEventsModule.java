/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */

package org.geoserver.cloud.gwc.event;

import org.geoserver.cloud.event.GeoServerEvent;
import tools.jackson.databind.module.SimpleModule;

/**
 * Registers the {@link GeoWebCacheEvent} types as subtypes of {@link GeoServerEvent}, to send them to the other service
 * instances as JSON. {@code GeoServerEvent} cannot list them itself: its module does not depend on GeoWebCache.
 */
@SuppressWarnings("serial")
public class GeoWebCacheEventsModule extends SimpleModule {

    public GeoWebCacheEventsModule() {
        super("GeoWebCacheEventsModule");
        registerSubtypes(TileLayerEvent.class, GridsetEvent.class, BlobStoreEvent.class, ConfigChangeEvent.class);
    }
}
