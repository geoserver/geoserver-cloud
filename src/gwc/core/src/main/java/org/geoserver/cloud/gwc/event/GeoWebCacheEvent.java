/* (c) 2022 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */

package org.geoserver.cloud.gwc.event;

import java.io.Serial;
import lombok.Getter;
import lombok.NonNull;
import lombok.Setter;
import org.geoserver.cloud.event.GeoServerEvent;
import org.geoserver.gwc.layer.TileLayerCatalogListener;
import org.springframework.context.ApplicationContext;
import org.springframework.core.style.ToStringCreator;

/**
 * Local {@link ApplicationContext} event issued to replace the tightly coupled {@link TileLayerCatalogListener} by
 * loosely coupled application events
 *
 * @since 1.0
 * @see GeoWebCacheEventsModule
 */
public abstract class GeoWebCacheEvent extends GeoServerEvent {

    @Serial
    private static final long serialVersionUID = 1L;

    public enum Type {
        CREATED,
        MODIFIED,
        DELETED
    }

    private @NonNull @Getter @Setter Type eventType;

    @SuppressWarnings("java:S2637")
    protected GeoWebCacheEvent() {
        // default constructor, needed for deserialization
    }

    protected GeoWebCacheEvent(@NonNull Type eventType) {
        super(System.currentTimeMillis(), resolveAuthor());
        this.eventType = eventType;
    }

    @Override
    public String toShortString() {
        return "%s[origin: %s, %s %s]"
                .formatted(getClass().getSimpleName(), getOrigin(), getEventType(), getObjectId());
    }

    protected @Override ToStringCreator toStringBuilder() {
        return super.toStringBuilder().append("eventType", getEventType()).append("object", getObjectId());
    }

    protected abstract String getObjectId();
}
