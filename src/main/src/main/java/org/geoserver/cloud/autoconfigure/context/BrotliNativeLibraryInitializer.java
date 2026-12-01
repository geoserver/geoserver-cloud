/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */

package org.geoserver.cloud.autoconfigure.context;

import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.util.ClassUtils;
import org.springframework.web.context.support.GenericWebApplicationContext;

/**
 * Loads the native library of brotli4j before the application makes HTTP requests, when brotli4j is on the classpath.
 *
 * <p>HttpClient 5.6 asks for responses compressed with Brotli and decodes them with brotli4j as soon as its classes are
 * on the classpath, but does not load its native library. The applications add brotli4j for the PMTiles data store,
 * which decodes Brotli tiles faster with it. Without the library, a response compressed with Brotli fails the request
 * with an {@link UnsatisfiedLinkError}. HttpClient 5.7 loads the library itself.
 *
 * @since 3.0.3
 */
@Slf4j
public class BrotliNativeLibraryInitializer implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    private static final String BROTLI4J_LOADER = "com.aayushatharva.brotli4j.Brotli4jLoader";

    @Override
    public void initialize(ConfigurableApplicationContext applicationContext) {
        // run once for the webapp context, ignore the actuator context
        if (!(applicationContext instanceof GenericWebApplicationContext)) {
            return;
        }
        ClassLoader classLoader = applicationContext.getClassLoader();
        if (ClassUtils.isPresent(BROTLI4J_LOADER, classLoader)) {
            loadNativeLibrary(classLoader);
        }
    }

    /**
     * Initializes the loader class of brotli4j, which loads the native library, and makes it throw the reason when it
     * could not. Called by reflection: this module does not depend on brotli4j.
     */
    private static void loadNativeLibrary(ClassLoader classLoader) {
        try {
            Class<?> loader = Class.forName(BROTLI4J_LOADER, true, classLoader);
            loader.getMethod("ensureAvailability").invoke(null);
            log.debug("Loaded the brotli4j native library");
        } catch (ReflectiveOperationException | LinkageError e) {
            log.warn("Could not load the brotli4j native library, HTTP responses compressed with Brotli will fail", e);
        }
    }
}
