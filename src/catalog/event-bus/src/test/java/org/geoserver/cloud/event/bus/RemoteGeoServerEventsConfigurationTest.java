/* (c) 2022 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */

package org.geoserver.cloud.event.bus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.binder.MeterBinder;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.ArrayList;
import java.util.List;
import org.geoserver.catalog.Catalog;
import org.geoserver.catalog.impl.WMSStoreInfoImpl;
import org.geoserver.catalog.impl.WorkspaceInfoImpl;
import org.geoserver.cloud.event.RemoteEventsResumed;
import org.geoserver.cloud.event.catalog.CatalogInfoAdded;
import org.geoserver.cloud.event.security.UsersAndGroupsChanged;
import org.geoserver.cloud.security.secrets.StoreSecretsCipher;
import org.geoserver.config.GeoServer;
import org.geoserver.jackson.databind.catalog.GeoServerCatalogModule;
import org.geoserver.jackson.databind.config.GeoServerConfigModule;
import org.geoserver.platform.config.UpdateSequence;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.listener.ConsumeOkEvent;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.annotation.UserConfigurations;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.cloud.bus.BusAutoConfiguration;
import org.springframework.cloud.bus.BusBridge;
import org.springframework.cloud.bus.ServiceMatcher;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationListener;
import org.springframework.context.PayloadApplicationEvent;

/** @since 1.0 */
class RemoteGeoServerEventsConfigurationTest {

    private final ServiceMatcher mockServiceMatcher = mock(ServiceMatcher.class);
    private final BusBridge mockBusBridge = mock(BusBridge.class);
    private final Catalog mockCatalog = mock(Catalog.class);
    private final GeoServer mockGeoserver = mock(GeoServer.class);
    private final UpdateSequence updateSequence = mock(UpdateSequence.class);

    private ApplicationContextRunner runner = new ApplicationContextRunner()
            .withBean(ServiceMatcher.class, () -> mockServiceMatcher)
            .withBean(BusBridge.class, () -> mockBusBridge)
            .withBean(UpdateSequence.class, () -> updateSequence)
            .withBean("rawCatalog", Catalog.class, () -> mockCatalog)
            .withBean("Geoserver", GeoServer.class, () -> mockGeoserver)
            .withConfiguration(AutoConfigurations.of(BusAutoConfiguration.class))
            .withConfiguration(UserConfigurations.of(RemoteGeoServerEventsConfiguration.class));

    @Test
    void enabledByDefault() {
        runner.run(context -> {
            assertThat(context).hasSingleBean(GeoServerCatalogModule.class);
            assertThat(context).hasSingleBean(GeoServerConfigModule.class);
            assertThat(context).hasSingleBean(InfoEventResolver.class);
            assertThat(context).hasSingleBean(RemoteGeoServerEventMapper.class);
            assertThat(context).hasSingleBean(RemoteGeoServerEventBridge.class);
            assertThat(context).hasSingleBean(RemoteEventsResumedPublisher.class);
        });
    }

    @Test
    void subscriptionResumesEvents() {
        List<RemoteEventsResumed> resumed = new ArrayList<>();
        ApplicationListener<PayloadApplicationEvent<RemoteEventsResumed>> recorder =
                ApplicationListener.forPayload(resumed::add);
        runner.withBean("resumedRecorder", ApplicationListener.class, () -> recorder)
                .run(context -> {
                    context.publishEvent(new ConsumeOkEvent(this, "geoserver.anonymous.queue", "consumer-1"));

                    assertThat(resumed).containsExactly(new RemoteEventsResumed("geoserver.anonymous.queue"));
                });
    }

    @Test
    void noPublisherWithoutRabbit() {
        runner.withClassLoader(new FilteredClassLoader(ConsumeOkEvent.class))
                .run(context -> assertThat(context).doesNotHaveBean(RemoteEventsResumedPublisher.class));
    }

    // the change is stored when the event is sent: the caller must not see the failure
    @Test
    void sendFailureNotRethrown() {
        failToSend();
        runner.run(context -> {
            context.publishEvent(UsersAndGroupsChanged.createLocal("default"));

            verify(mockBusBridge).send(any());
        });
    }

    @Test
    void encryptionFailureNotRethrown() {
        StoreSecretsCipher cipher = mock(StoreSecretsCipher.class);
        when(cipher.canEncrypt()).thenThrow(new IllegalStateException("no keystore"));
        when(mockServiceMatcher.getBusId()).thenReturn("app:1");

        runner.withBean(StoreSecretsCipher.class, () -> cipher).run(context -> {
            context.publishEvent(CatalogInfoAdded.createLocal(1, wmsStore()));

            verify(cipher).canEncrypt();
            verify(mockBusBridge, never()).send(any());
            assertThat(sendFailures(context)).isEqualTo(1);
        });
    }

    @Test
    void sendFailuresCounted() {
        failToSend();
        runner.run(context -> {
            assertThat(sendFailures(context)).isZero();

            context.publishEvent(UsersAndGroupsChanged.createLocal("default"));
            context.publishEvent(UsersAndGroupsChanged.createLocal("ldap"));

            assertThat(sendFailures(context)).isEqualTo(2);
        });
    }

    @Test
    void noMetricWithoutMicrometer() {
        runner.withClassLoader(new FilteredClassLoader(MeterBinder.class)).run(context -> assertThat(context)
                .hasNotFailed()
                .hasSingleBean(RemoteGeoServerEventBridge.class)
                .doesNotHaveBean(MeterBinder.class));
    }

    private void failToSend() {
        when(mockServiceMatcher.getBusId()).thenReturn("app:1");
        when(mockServiceMatcher.isFromSelf(any())).thenReturn(true);
        doThrow(new IllegalStateException("broker down")).when(mockBusBridge).send(any());
    }

    private WMSStoreInfoImpl wmsStore() {
        WorkspaceInfoImpl workspace = new WorkspaceInfoImpl();
        workspace.setId("ws1");
        workspace.setName("ws");
        WMSStoreInfoImpl store = new WMSStoreInfoImpl(mockCatalog);
        store.setId("wms1");
        store.setName("wms");
        store.setWorkspace(workspace);
        return store;
    }

    private static double sendFailures(ApplicationContext context) {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        context.getBean(MeterBinder.class).bindTo(registry);
        return registry.get("geoserver.bus.send.failures").functionCounter().count();
    }
}
