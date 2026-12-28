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
@JsonTypeName("BlobStoreEvent")
public class BlobStoreEvent extends GeoWebCacheEvent {
    @Serial
    private static final long serialVersionUID = 1L;

    private @Getter @Setter String blobStoreId;

    private @Getter @Setter String oldName;

    @JsonCreator
    protected BlobStoreEvent() {
        // default constructor, needed for deserialization
    }

    public BlobStoreEvent(@NonNull Type eventType, @NonNull String blobStoreName) {
        super(eventType);
        this.blobStoreId = blobStoreName;
    }

    public BlobStoreEvent(@NonNull Type eventType, String oldName, @NonNull String blobStoreName) {
        super(eventType);
        this.oldName = oldName;
        this.blobStoreId = blobStoreName;
    }

    protected @Override String getObjectId() {
        return blobStoreId;
    }
}
