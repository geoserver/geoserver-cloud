/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.cloud.gwc.bus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.geoserver.cloud.gwc.event.TileLayerEvent;
import org.junit.jupiter.api.Test;

class GeoWebCacheRemoteEventsBrokerTest {

    @Test
    void sendFailureNotRethrown() {
        List<Object> attempts = new ArrayList<>();
        Consumer<Object> busDown = event -> {
            attempts.add(event);
            throw new IllegalStateException("bus down");
        };
        GeoWebCacheRemoteEventsBroker broker =
                new GeoWebCacheRemoteEventsBroker(() -> "gwc:1", remoteEvent -> true, busDown);
        TileLayerEvent created = TileLayerEvent.created(this, "id", "ws:roads");

        assertThatCode(() -> broker.publishRemoteEvent(created)).doesNotThrowAnyException();

        assertThat(attempts).singleElement().isInstanceOf(RemoteTileLayerEvent.class);
    }
}
