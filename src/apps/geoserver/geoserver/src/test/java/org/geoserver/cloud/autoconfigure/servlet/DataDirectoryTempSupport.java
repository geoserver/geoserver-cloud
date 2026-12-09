/* (c) 2020 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */

package org.geoserver.cloud.autoconfigure.servlet;

import java.nio.file.Path;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

// Closes the application context before JUnit deletes the temporary data directory. An open context
// keeps watching the security files and writes to the directory while JUnit deletes it.
@DirtiesContext
public class DataDirectoryTempSupport {

    @TempDir
    protected static Path tempDataDir;

    @DynamicPropertySource
    static void setDynamicProperties(DynamicPropertyRegistry registry) {
        registry.add(
                "geoserver.backend.data-directory.location",
                () -> tempDataDir.toAbsolutePath().toString());
        // no service role: these tests cover the main and servlet context configuration only
        registry.add("geoserver.services", () -> "");
    }
}
