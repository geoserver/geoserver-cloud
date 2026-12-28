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

/** @since 1.0 */
@JsonTypeName("GridsetEvent")
public class GridsetEvent extends GeoWebCacheEvent {
    @Serial
    private static final long serialVersionUID = 1L;

    private @Getter @Setter String gridsetId;

    @JsonCreator
    protected GridsetEvent() {
        // default constructor, needed for deserialization
    }

    public GridsetEvent(@NonNull Type eventType, @NonNull String gridsetId) {
        super(eventType);
        this.gridsetId = gridsetId;
    }

    protected @Override String getObjectId() {
        return gridsetId;
    }
}
