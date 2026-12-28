/* (c) 2025 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */

package org.geoserver.cloud.gwc.event;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;

@JsonTypeName("ConfigChangeEvent")
@SuppressWarnings("serial")
public class ConfigChangeEvent extends GeoWebCacheEvent {

    public static final String OBJECT_ID = "gwcConfig";

    @JsonCreator
    protected ConfigChangeEvent() {
        // default constructor, needed for deserialization
    }

    private ConfigChangeEvent(Type eventType) {
        super(eventType);
    }

    public static ConfigChangeEvent createLocal() {
        return new ConfigChangeEvent(Type.MODIFIED);
    }

    @Override
    protected String getObjectId() {
        return OBJECT_ID;
    }
}
