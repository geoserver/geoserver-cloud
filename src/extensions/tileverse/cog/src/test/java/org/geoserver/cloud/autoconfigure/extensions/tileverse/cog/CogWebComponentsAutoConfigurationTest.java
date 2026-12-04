/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.cloud.autoconfigure.extensions.tileverse.cog;

import static org.assertj.core.api.Assertions.assertThat;

import io.tileverse.geotools.cog.CogFormat;
import org.geoserver.web.GeoServerApplication;
import org.geoserver.web.data.resource.DataStorePanelInfo;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** Test suite for {@link CogWebComponentsAutoConfiguration} */
class CogWebComponentsAutoConfigurationTest {

    private static final String PREFIX = "geoserver.extension.tileverse.cog";
    private static final String PANEL = "tileverseCogCoverageStorePanel";

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(
                    AutoConfigurations.of(CogAutoConfiguration.class, CogWebComponentsAutoConfiguration.class));

    private final ApplicationContextRunner webUiRunner =
            contextRunner.withPropertyValues("geoserver.service.webui.enabled=true");

    @Test
    void panelAbsentOutsideWebUiService() {
        contextRunner.run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(PANEL));
    }

    @Test
    void panelAbsentWithoutWebUiClasses() {
        webUiRunner
                .withClassLoader(new FilteredClassLoader(GeoServerApplication.class))
                .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(PANEL));
    }

    @Test
    void panelPresentInWebUiService() {
        webUiRunner.run(context -> {
            assertThat(context).hasNotFailed().hasBean(PANEL);
            DataStorePanelInfo panel = context.getBean(PANEL, DataStorePanelInfo.class);
            assertThat(panel.getFactoryClass()).isEqualTo(CogFormat.class);
        });
    }

    @Test
    void panelAbsentWhenDisabled() {
        webUiRunner
                .withPropertyValues(PREFIX + ".enabled=false")
                .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(PANEL));
    }
}
