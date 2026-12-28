/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.cloud.autoconfigure.gwc.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import io.micrometer.core.instrument.binder.MeterBinder;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.ArrayList;
import java.util.List;
import org.geoserver.catalog.Catalog;
import org.geoserver.cloud.autoconfigure.event.bus.GeoServerBusIntegrationAutoConfiguration;
import org.geoserver.cloud.gwc.event.GeoWebCacheEvent;
import org.geoserver.cloud.gwc.event.TileLayerEvent;
import org.geoserver.config.GeoServer;
import org.geoserver.platform.config.UpdateSequence;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.cloud.bus.BusAutoConfiguration;
import org.springframework.cloud.bus.BusBridge;
import org.springframework.cloud.bus.BusConsumer;
import org.springframework.cloud.bus.PathServiceMatcherAutoConfiguration;
import org.springframework.cloud.bus.event.RemoteApplicationEvent;
import org.springframework.cloud.bus.jackson.BusJacksonAutoConfiguration;
import org.springframework.context.ApplicationContext;
import org.springframework.context.event.EventListener;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageHeaders;
import org.springframework.messaging.converter.MessageConverter;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.util.MimeTypeUtils;
import tools.jackson.databind.json.JsonMapper;

class GeoWebCacheRemoteEventsAutoConfigurationTest {

    private final BusBridge bus = mock(BusBridge.class);

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withBean(BusBridge.class, () -> bus)
            .withBean(UpdateSequence.class, () -> mock(UpdateSequence.class))
            .withBean("rawCatalog", Catalog.class, () -> mock(Catalog.class))
            .withBean("geoServer", GeoServer.class, () -> mock(GeoServer.class))
            .withBean(EventRecorder.class)
            .withConfiguration(AutoConfigurations.of(
                    JacksonAutoConfiguration.class,
                    PathServiceMatcherAutoConfiguration.class,
                    BusAutoConfiguration.class,
                    BusJacksonAutoConfiguration.class,
                    GeoServerBusIntegrationAutoConfiguration.class,
                    GeoWebCacheRemoteEventsAutoConfiguration.class))
            .withPropertyValues("geoserver.services=gwc");

    @Test
    void receivedByOtherInstance() {
        Message<?> message = send(TileLayerEvent.created("layer-id", "ws:roads"));

        instance("gwc:2").run(context -> {
            receive(context, message);

            List<GeoWebCacheEvent> received = context.getBean(EventRecorder.class).events;
            assertThat(received).singleElement().isInstanceOfSatisfying(TileLayerEvent.class, event -> {
                assertThat(event.isRemote()).isTrue();
                assertThat(event.getEventType()).isEqualTo(GeoWebCacheEvent.Type.CREATED);
                assertThat(event.getPublishedId()).isEqualTo("layer-id");
                assertThat(event.getName()).isEqualTo("ws:roads");
            });
        });
    }

    @Test
    void sendFailureCounted() {
        doThrow(new IllegalStateException("bus down")).when(bus).send(any());

        instance("gwc:1").run(context -> {
            context.publishEvent(TileLayerEvent.created("layer-id", "ws:roads"));

            assertThat(sendFailures(context)).isOne();
        });
    }

    private ApplicationContextRunner instance(String busId) {
        return runner.withPropertyValues("spring.cloud.bus.id=" + busId);
    }

    /** Publishes the event in an instance, and returns the message sent to the bus. */
    private Message<?> send(GeoWebCacheEvent event) {
        List<Message<?>> sent = new ArrayList<>();
        instance("gwc:1").run(context -> {
            context.publishEvent(event);

            ArgumentCaptor<RemoteApplicationEvent> busEvent = ArgumentCaptor.forClass(RemoteApplicationEvent.class);
            verify(bus).send(busEvent.capture());
            sent.add(encode(context, busEvent.getValue()));
        });
        return sent.getFirst();
    }

    private static Message<byte[]> encode(ApplicationContext context, RemoteApplicationEvent busEvent) {
        byte[] json = context.getBean(JsonMapper.class).writeValueAsBytes(busEvent);
        return MessageBuilder.withPayload(json)
                .setHeader(MessageHeaders.CONTENT_TYPE, MimeTypeUtils.APPLICATION_JSON)
                .build();
    }

    /** Decodes the message with the converter of Spring Cloud Bus, and handles it as one arriving from the bus. */
    private static void receive(ApplicationContext context, Message<?> message) {
        MessageConverter converter = context.getBean("busJsonConverter", MessageConverter.class);
        Object busEvent = converter.fromMessage(message, RemoteApplicationEvent.class);
        context.getBean(BusConsumer.class).accept((RemoteApplicationEvent) busEvent);
    }

    private static double sendFailures(ApplicationContext context) {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        context.getBean(MeterBinder.class).bindTo(registry);
        return registry.get("geoserver.bus.send.failures").functionCounter().count();
    }

    static class EventRecorder {

        private final List<GeoWebCacheEvent> events = new ArrayList<>();

        @EventListener(GeoWebCacheEvent.class)
        void record(GeoWebCacheEvent event) {
            events.add(event);
        }
    }
}
