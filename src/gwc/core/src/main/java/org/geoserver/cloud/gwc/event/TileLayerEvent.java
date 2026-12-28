/* (c) 2022 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */

package org.geoserver.cloud.gwc.event;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.io.Serial;
import lombok.Getter;
import lombok.NonNull;
import lombok.Setter;
import org.geoserver.gwc.layer.TileLayerCatalogListener;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationContext;
import org.springframework.core.style.ToStringCreator;

/**
 * Local {@link ApplicationContext} event issued to replace the tightly coupled {@link TileLayerCatalogListener} by
 * loosely coupled application events
 *
 * @since 1.0
 */
@JsonTypeName("TileLayerEvent")
public class TileLayerEvent extends GeoWebCacheEvent {

    @Serial
    private static final long serialVersionUID = 1L;

    private @NonNull @Getter @Setter String publishedId;
    private @NonNull @Getter @Setter String name;
    private @Getter @Setter String oldName;

    @JsonCreator
    @SuppressWarnings("java:S2637")
    protected TileLayerEvent() {
        // default constructor, needed for deserialization
    }

    public TileLayerEvent(@NonNull Type eventType, @NonNull String layerId, @NonNull String layerName) {
        super(eventType);
        this.publishedId = layerId;
        this.name = layerName;
    }

    public static TileLayerEvent created(@NonNull String publishedId, @NonNull String layerName) {
        return valueOf(Type.CREATED, publishedId, layerName, null);
    }

    public static TileLayerEvent deleted(@NonNull String publishedId, @NonNull String layerName) {
        return valueOf(Type.DELETED, publishedId, layerName, null);
    }

    public static TileLayerEvent modified(
            @NonNull String publishedId, @NonNull String layerName, @Nullable String oldName) {
        return valueOf(Type.MODIFIED, publishedId, layerName, oldName);
    }

    private static TileLayerEvent valueOf(
            @NonNull Type eventType, @NonNull String publishedId, @NonNull String layerName, String oldName) {
        TileLayerEvent event = new TileLayerEvent(eventType, publishedId, layerName);
        event.setOldName(oldName);
        return event;
    }

    @Override
    public String toShortString() {
        return "%s[origin: %s, %s %s, id: %s]"
                .formatted(getClass().getSimpleName(), getOrigin(), getEventType(), getName(), getPublishedId());
    }

    protected @Override ToStringCreator toStringBuilder() {
        return super.toStringBuilder().append("name", getName()).append("oldName", getOldName());
    }

    protected @Override String getObjectId() {
        return publishedId;
    }
}
