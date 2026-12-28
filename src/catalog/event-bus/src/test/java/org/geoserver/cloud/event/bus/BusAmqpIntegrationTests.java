/* (c) 2025 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */

/*
 * Copyright 2015-2020 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file except
 * in compliance with the License. You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed under the License
 * is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express
 * or implied. See the License for the specific language governing permissions and limitations under
 * the License.
 */

package org.geoserver.cloud.event.bus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.net.ServerSocket;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NonNull;
import lombok.experimental.Accessors;
import org.geoserver.catalog.Catalog;
import org.geoserver.catalog.CatalogInfo;
import org.geoserver.catalog.CatalogTestData;
import org.geoserver.catalog.Info;
import org.geoserver.catalog.LayerGroupInfo;
import org.geoserver.catalog.LayerInfo;
import org.geoserver.catalog.NamespaceInfo;
import org.geoserver.catalog.ResourceInfo;
import org.geoserver.catalog.StoreInfo;
import org.geoserver.catalog.StyleInfo;
import org.geoserver.catalog.WorkspaceInfo;
import org.geoserver.catalog.impl.ClassMappings;
import org.geoserver.catalog.impl.LayerGroupStyle;
import org.geoserver.catalog.impl.ModificationProxy;
import org.geoserver.catalog.plugin.CatalogPlugin;
import org.geoserver.catalog.plugin.Patch;
import org.geoserver.catalog.plugin.PropertyDiff;
import org.geoserver.catalog.plugin.resolving.ProxyUtils;
import org.geoserver.cloud.event.GeoServerEvent;
import org.geoserver.cloud.event.catalog.CatalogInfoAdded;
import org.geoserver.cloud.event.catalog.CatalogInfoModified;
import org.geoserver.cloud.event.config.ConfigInfoModified;
import org.geoserver.cloud.event.info.ConfigInfoType;
import org.geoserver.cloud.event.info.InfoAdded;
import org.geoserver.cloud.event.info.InfoEvent;
import org.geoserver.cloud.event.info.InfoModified;
import org.geoserver.cloud.event.info.InfoRemoved;
import org.geoserver.cloud.event.lifecycle.LifecycleEvent;
import org.geoserver.config.GeoServer;
import org.geoserver.config.GeoServerInfo;
import org.geoserver.config.LoggingInfo;
import org.geoserver.config.ServiceInfo;
import org.geoserver.config.SettingsInfo;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.rabbitmq.RabbitMQContainer;

@SpringBootTest(
        webEnvironment = RANDOM_PORT,
        classes = {TestConfigurationAutoConfiguration.class, BusEventCollector.class},
        properties = {
            "spring.cloud.bus.enabled=true",
            "spring.cloud.bus.id=app:1",
            "spring.cloud.stream.bindings.springCloudBusOutput.producer.errorChannelEnabled=true",
            "spring.autoconfigure.exclude=org.springframework.cloud.stream.test.binder.TestSupportBinderAutoConfiguration",
            "logging.level.root=WARN",
            "logging.level.org.geoserver.cloud.event.bus.BusEventCollector=warn",
            "logging.level.org.geoserver.cloud.bus.integration=info",
            "logging.level.org.springframework.cloud.bus.BusConsumer=info"
        })
@Testcontainers
public abstract class BusAmqpIntegrationTests {

    @Container
    private static final RabbitMQContainer rabbitMQContainer = new RabbitMQContainer("rabbitmq:4-management-alpine");

    protected static ConfigurableApplicationContext remoteAppContext;
    private @Autowired ConfigurableApplicationContext localAppContext;

    protected @Autowired GeoServer geoserver;
    protected @Autowired CatalogPlugin catalog;

    protected CatalogTestData testData;

    protected EventsCaptor eventsCaptor;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.rabbitmq.host", rabbitMQContainer::getHost);
        registry.add("spring.rabbitmq.port", rabbitMQContainer::getAmqpPort);
    }

    @BeforeAll
    static void setUpRemoteApplicationContext() {

        remoteAppContext = newApplicationContext("app:2", rabbitMQContainer.getAmqpPort());
    }

    /** Starts a service instance with RabbitMQ down: nothing listens on the configured port. */
    protected static ConfigurableApplicationContext newApplicationContextWithBrokerDown(Class<?>... configurations)
            throws IOException {
        return newApplicationContext("app:3", closedPort(), configurations);
    }

    private static ConfigurableApplicationContext newApplicationContext(
            String busId, int amqpPort, Class<?>... configurations) {
        return new SpringApplicationBuilder(TestConfigurationAutoConfiguration.class, BusEventCollector.class)
                .sources(configurations)
                .run(
                        "--spring.cloud.bus.enabled=true",
                        "--server.port=0",
                        "--spring.rabbitmq.host=" + rabbitMQContainer.getHost(),
                        "--spring.rabbitmq.port=" + amqpPort,
                        "--spring.cloud.bus.id=" + busId,
                        "--spring.autoconfigure.exclude=org.springframework.cloud.stream.test.binder.TestSupportBinderAutoConfiguration");
    }

    private static int closedPort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    @AfterAll
    static void afterAll() {
        if (remoteAppContext != null) {
            remoteAppContext.close();
        }
    }

    protected void setupClean() {
        eventsCaptor.stop().clear();

        testData.initCatalog(true).initConfig(true).initialize();

        Catalog remoteCatalog = remoteAppContext.getBean("rawCatalog", Catalog.class);
        GeoServer remoteGeoserver = remoteAppContext.getBean(GeoServer.class);
        CatalogTestData remoteTestData = CatalogTestData.empty(() -> remoteCatalog, () -> remoteGeoserver)
                .initialize();
        remoteTestData.initCatalog(true).initConfig(true).initialize();
    }

    @BeforeEach
    public void before() {
        assertThat(rabbitMQContainer.isRunning()).isTrue();
        BusEventCollector localAppEvents = localAppContext.getBean(BusEventCollector.class);
        BusEventCollector remoteAppEvents = remoteAppContext.getBean(BusEventCollector.class);
        this.eventsCaptor = new EventsCaptor(localAppEvents, remoteAppEvents);

        eventsCaptor.stop().clear().captureEventsOf(InfoEvent.class);

        testData = CatalogTestData.empty(() -> catalog, () -> geoserver).initialize();
    }

    @AfterEach
    void after() {
        eventsCaptor.stop();
        eventsCaptor.clear();
        testData.deleteAll();
    }

    protected <T extends Info, E extends InfoRemoved> E testRemoteRemoveEvent(
            T info, Consumer<T> remover, Class<E> eventType) {

        this.eventsCaptor.clear().start();
        remover.accept(info);

        RemoteGeoServerEvent event = eventsCaptor.local().expectOne(eventType);
        assertRemoteEvent(info, event);

        // local-remote event ok, check the one sent over the wire

        RemoteGeoServerEvent parsedSentEvent = eventsCaptor.remote().expectOne(eventType);
        assertRemoteEvent(info, parsedSentEvent);
        return eventType.cast(event.getEvent());
    }

    protected <T extends Info> Patch testCatalogInfoModifyEvent( //
            @NonNull T info, //
            @NonNull Consumer<T> modifier, //
            @NonNull Consumer<T> saver) {
        return testRemoteModifyEvent(info, modifier, saver, CatalogInfoModified.class, true);
    }

    protected <T extends Info> Patch testCatalogInfoModifyEventNoEquals( //
            @NonNull T info, //
            @NonNull Consumer<T> modifier, //
            @NonNull Consumer<T> saver) {
        return testRemoteModifyEvent(info, modifier, saver, CatalogInfoModified.class, false);
    }

    protected <T extends Info> Patch testConfigInfoModifyEvent( //
            @NonNull T info, //
            @NonNull Consumer<T> modifier, //
            @NonNull Consumer<T> saver) {
        return testRemoteModifyEvent(info, modifier, saver, ConfigInfoModified.class, true);
    }

    protected <T extends Info> Patch testConfigInfoModifyEventNoEquals( //
            @NonNull T info, //
            @NonNull Consumer<T> modifier, //
            @NonNull Consumer<T> saver) {
        return testRemoteModifyEvent(info, modifier, saver, ConfigInfoModified.class, false);
    }

    protected <T extends Info> Patch testRemoteModifyEvent( //
            @NonNull T info, //
            @NonNull Consumer<T> modifier, //
            @NonNull Consumer<T> saver,
            @NonNull Class<? extends InfoModified> eventType) {
        return testRemoteModifyEvent(info, modifier, saver, eventType, true);
    }

    protected <T extends Info> Patch testRemoteModifyEvent( //
            @NonNull T info, //
            @NonNull Consumer<T> modifier, //
            @NonNull Consumer<T> saver,
            @NonNull Class<? extends InfoModified> eventType,
            boolean comparePatch) {

        this.eventsCaptor.stop().clear();

        final Class<T> type = resolveInfoInterface(info);
        final ConfigInfoType infoType = ConfigInfoType.valueOf(info);
        T proxy = ModificationProxy.create(ModificationProxy.unwrap(info), type);
        modifier.accept(proxy);

        Patch expected = resolveExpectedDiff(proxy).clean().toPatch();
        assertThat(expected.size()).isPositive();

        this.eventsCaptor.start();
        saver.accept(proxy);

        RemoteGeoServerEvent localRemoteEvent = eventsCaptor.local().expectOne(eventType, infoType);
        assertRemoteEvent(info, localRemoteEvent);

        RemoteGeoServerEvent sentRemoteEvent = eventsCaptor.remote().expectOne(eventType, infoType);
        assertRemoteEvent(info, sentRemoteEvent);

        InfoModified localModifyEvent = (InfoModified) localRemoteEvent.getEvent();
        InfoModified remoteModifyEvent = (InfoModified) sentRemoteEvent.getEvent();

        Patch localPatch = localModifyEvent.getPatch();
        Patch remotePatch = remoteModifyEvent.getPatch();

        assertEquals(expected.getPropertyNames(), localPatch.getPropertyNames());
        assertEquals(expected.getPropertyNames(), remotePatch.getPropertyNames());
        if (comparePatch) {
            assertEquals(expected, localPatch);
            assertEquals(expected, remotePatch);
        }
        return remotePatch;
    }

    protected <T extends Info> PropertyDiff resolveExpectedDiff(T proxy) {
        ModificationProxy h = (ModificationProxy) Proxy.getInvocationHandler(proxy);
        List<String> propertyNames = h.getPropertyNames();
        List<Object> newValues = h.getNewValues();
        List<Object> oldValues = h.getOldValues();
        assertFalse(propertyNames.isEmpty(), "Test should change at least one property");

        return PropertyDiff.valueOf(propertyNames, oldValues, newValues);
    }

    @SuppressWarnings("unchecked")
    protected <T extends Info> Class<T> resolveInfoInterface(T info) {
        Class<T> type;
        ClassMappings classMappings =
                ClassMappings.fromImpl(ModificationProxy.unwrap(info).getClass());
        if (classMappings != null) {
            type = (Class<T>) classMappings.getInterface();
        } else if (info instanceof GeoServerInfo) {
            type = (Class<T>) GeoServerInfo.class;
        } else if (info instanceof SettingsInfo) {
            type = (Class<T>) SettingsInfo.class;
        } else if (info instanceof LoggingInfo) {
            type = (Class<T>) LoggingInfo.class;
        } else {
            throw new IllegalArgumentException("Unknown Info type: " + info);
        }
        return type;
    }

    protected <T extends Info> RemoteGeoServerEvent testRemoteCatalogInfoAddEvent(CatalogInfo info) {
        return testRemoteAddEvent(info, catalog::add, CatalogInfoAdded.class);
    }

    protected <T extends Info> RemoteGeoServerEvent testRemoteCatalogInfoAddEvent(T info, Consumer<T> addOp) {
        return testRemoteAddEvent(info, addOp, CatalogInfoAdded.class);
    }

    @SuppressWarnings({"rawtypes"})
    protected <T extends Info> RemoteGeoServerEvent testRemoteAddEvent(
            T info, Consumer<T> addOp, Class<? extends InfoAdded> eventType) {

        this.eventsCaptor.stop().clear().captureEventsOf(eventType);
        eventsCaptor.start();
        addOp.accept(info);

        final ConfigInfoType infoType = ConfigInfoType.valueOf(info);

        RemoteGeoServerEvent localRemoteEvent = eventsCaptor.local().expectOne(eventType, infoType);
        assertThat(localRemoteEvent.getEvent().isRemote()).isFalse();
        assertThat(localRemoteEvent.getEvent().isLocal()).isTrue();
        assertRemoteEvent(info, localRemoteEvent);

        // ok, that's the event published to the local application context, and which
        // spring-cloud-bus took care of not re-publishing. Let's capture the actual out-bound
        // message that traveled through the bus channel to the second application
        RemoteGeoServerEvent remoteRemoteEvent = eventsCaptor.remote().expectOne(eventType, infoType);
        assertThat(remoteRemoteEvent.getEvent().isRemote()).isTrue();
        assertThat(remoteRemoteEvent.getEvent().isLocal()).isFalse();
        assertRemoteEvent(info, remoteRemoteEvent);
        return remoteRemoteEvent;
    }

    protected <T extends Info> void assertRemoteEvent(T info, RemoteGeoServerEvent busEvent) {
        assertNotNull(busEvent.getId());
        assertNotNull(busEvent.getOriginService());
        assertEquals("**", busEvent.getDestinationService());

        GeoServerEvent event = busEvent.getEvent();
        assertNotNull(event);
        assertNotNull(((InfoEvent) event).getObjectId());

        final ConfigInfoType infoType = ((InfoEvent) event).getObjectType();
        assertThat(infoType).isNotNull();
        ConfigInfoType expectedType = ConfigInfoType.valueOf(info);
        assertThat(infoType).isEqualTo(expectedType);

        switch (infoType) {
            case CATALOG, GEOSERVER, LOGGING:
                assertNotNull(((InfoEvent) event).getObjectId());
                break;
            default:
                assertEquals(info.getId(), ((InfoEvent) event).getObjectId());
                break;
        }
        assertThat(infoType.isInstance(info)).isTrue();

        if (event instanceof InfoAdded e) {
            Info object = e.getObject();
            assertThat(object).isNotNull();
            assertThat(infoType.isInstance(object)).isTrue();
            assertThat(object.getId()).isEqualTo(info.getId());

            assertResolved(object);
        }

        if (event instanceof InfoModified modifyEvent) {
            assertThat(modifyEvent.getPatch()).isNotNull();
        }
    }

    protected void assertResolved(Info info) {
        if (null == info || ProxyUtils.isResolvingProxy(info)) {
            return;
        }
        switch (info) {
            case StoreInfo store:
                assertCatalogSet(store, store::getCatalog);
                assertResolved(store.getWorkspace());
                break;
            case ResourceInfo resource:
                assertCatalogSet(resource, resource::getCatalog);
                assertResolved(resource.getNamespace());
                assertResolved(resource.getStore());
                break;
            case StyleInfo style:
                assertResolved(style.getWorkspace());
                break;
            case LayerInfo layer:
                assertResolved(layer.getDefaultStyle());
                assertResolved(layer.getResource());
                break;
            case LayerGroupInfo lg:
                assertResolved(lg.getWorkspace());
                assertResolved(lg.getRootLayer());
                assertResolved(lg.getRootLayerStyle());
                lg.getStyles().forEach(this::assertResolved);
                lg.getLayers().forEach(this::assertResolved);
                lg.getLayerGroupStyles().forEach(this::assertResolved);
                break;
            case LayerGroupStyle lgs:
                lgs.getLayers().forEach(this::assertResolved);
                lgs.getStyles().forEach(this::assertResolved);
                break;
            case NamespaceInfo _:
                break;
            case WorkspaceInfo _:
                break;
            case ServiceInfo _:
                break;
            case SettingsInfo _:
                break;
            default:
                throw new IllegalArgumentException(String.valueOf(info));
        }
    }

    private void assertCatalogSet(Info info, Supplier<Catalog> accessor) {
        assertThat(accessor.get())
                .as("%s does not have its catalog property set".formatted(info))
                .isNotNull();
    }

    protected void assertNotAProxy(Info info, Class<? extends Info> expected) {
        assertThat(ProxyUtils.isResolvingProxy(info))
                .as("Expected %s, got ResolvingProxy %s".formatted(expected.getSimpleName(), info.getId()))
                .isFalse();
    }

    @Accessors(fluent = true)
    @AllArgsConstructor
    protected static class EventsCaptor {
        final @Getter BusEventCollector local;
        final @Getter BusEventCollector remote;

        public <E extends GeoServerEvent> EventsCaptor captureEventsOf(Class<E> type) {
            local.capture(type);
            remote.capture(type);
            return this;
        }

        public <E extends LifecycleEvent> EventsCaptor captureLifecycleEventsOf(Class<E> type) {
            local.captureLifecycle(type);
            remote.captureLifecycle(type);
            return this;
        }

        public EventsCaptor stop() {
            remote.stop();
            local.stop();
            return this;
        }

        public EventsCaptor start() {
            local.start();
            remote.start();
            return this;
        }

        public EventsCaptor clear() {
            remote.clear();
            local.clear();
            return this;
        }
    }
}
