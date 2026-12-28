/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.cloud.gwc.event;

import static org.assertj.core.api.Assertions.assertThat;

import org.geoserver.cloud.event.GeoServerEvent;
import org.geoserver.cloud.gwc.event.GeoWebCacheEvent.Type;
import org.geotools.jackson.databind.util.ObjectMapperUtil;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class GeoWebCacheEventsModuleTest {

    private final ObjectMapper mapper = ObjectMapperUtil.newObjectMapper()
            .rebuild()
            .addModule(new GeoWebCacheEventsModule())
            .build();

    @Test
    void tileLayerEvent() {
        TileLayerEvent read = roundTrip(TileLayerEvent.modified("layer-id", "ws:roads", "ws:streets"));

        assertThat(read.getEventType()).isEqualTo(Type.MODIFIED);
        assertThat(read.getPublishedId()).isEqualTo("layer-id");
        assertThat(read.getName()).isEqualTo("ws:roads");
        assertThat(read.getOldName()).isEqualTo("ws:streets");
    }

    @Test
    void gridsetEvent() {
        GridsetEvent read = roundTrip(new GridsetEvent(Type.DELETED, "EPSG:4326"));

        assertThat(read.getEventType()).isEqualTo(Type.DELETED);
        assertThat(read.getGridsetId()).isEqualTo("EPSG:4326");
    }

    @Test
    void blobStoreEvent() {
        BlobStoreEvent read = roundTrip(new BlobStoreEvent(Type.MODIFIED, "old", "new"));

        assertThat(read.getEventType()).isEqualTo(Type.MODIFIED);
        assertThat(read.getBlobStoreId()).isEqualTo("new");
        assertThat(read.getOldName()).isEqualTo("old");
    }

    @Test
    void configChangeEvent() {
        ConfigChangeEvent read = roundTrip(ConfigChangeEvent.createLocal());

        assertThat(read.getEventType()).isEqualTo(Type.MODIFIED);
    }

    /** Writes the event as JSON, and reads it as the payload of a bus message: a {@link GeoServerEvent}. */
    @SuppressWarnings("unchecked")
    private <E extends GeoWebCacheEvent> E roundTrip(E event) {
        String json = mapper.writeValueAsString(event);
        GeoServerEvent read = mapper.readValue(json, GeoServerEvent.class);

        assertThat(read).isInstanceOf(event.getClass());
        assertThat(read.getTimestamp()).isEqualTo(event.getTimestamp());
        return (E) read;
    }
}
