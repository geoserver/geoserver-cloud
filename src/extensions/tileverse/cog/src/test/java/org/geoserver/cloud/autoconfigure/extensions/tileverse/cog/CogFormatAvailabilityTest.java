/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.cloud.autoconfigure.extensions.tileverse.cog;

import static org.assertj.core.api.Assertions.assertThat;

import io.tileverse.geotools.cog.CogFormat;
import io.tileverse.geotools.cog.CogFormatFactorySpi;
import java.util.Set;
import org.geotools.coverage.grid.io.AbstractGridFormat;
import org.geotools.coverage.grid.io.GridFormatFactorySpi;
import org.geotools.coverage.grid.io.GridFormatFinder;
import org.junit.jupiter.api.Test;

/**
 * The "COG" grid format is discovered through SPI, not registered as a bean. This test proves the extension's classpath
 * makes it available, which requires the imageio-ext TIFF reader and the tileverse-storage registry.
 */
class CogFormatAvailabilityTest {

    @Test
    void cogFormatFactoryIsAvailable() {
        assertThat(new CogFormatFactorySpi().isAvailable()).isTrue();
    }

    @Test
    void gridFormatFinderListsTheCogFormat() {
        Set<GridFormatFactorySpi> factories = GridFormatFinder.getAvailableFormats();
        assertThat(factories).anySatisfy(factory -> {
            assertThat(factory).isInstanceOf(CogFormatFactorySpi.class);
            AbstractGridFormat format = factory.createFormat();
            assertThat(format).isInstanceOf(CogFormat.class);
            assertThat(format.getName()).isEqualTo("COG");
        });
    }
}
