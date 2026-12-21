/* (c) 2023 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */

package org.geoserver.cloud.backend.pgconfig.resource;

import java.util.ConcurrentModificationException;
import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.Logger;
import lombok.extern.slf4j.Slf4j;
import org.geoserver.platform.resource.LockProvider;
import org.geoserver.platform.resource.Resource.Lock;
import org.geotools.util.logging.Logging;
import org.springframework.dao.DataAccessException;
import org.springframework.integration.jdbc.lock.JdbcLockRegistry;
import org.springframework.integration.support.locks.LockRegistry;
import org.springframework.transaction.TransactionException;

/**
 * Adapts a spring-integration-jdbc's {@link LockRegistry} to a GeoServer {@link LockProvider}
 *
 * <p>Of most interest here is using a {@link LockRegistry} backed by a
 * {@link org.springframework.integration.jdbc.lock.DefaultLockRepository} to provide distributed locking on a clustered
 * environment using the database to hold the locks.
 *
 * <p>Losing the database connection, as during a PostgreSQL primary failover, fails a lock operation with a non
 * transient error that {@link JdbcLockRegistry} does not retry. Acquiring a lock is hence retried with an exponential
 * back-off, and a failure to release a lock is logged instead of failing the operation that held it, whose work is
 * already done. The lock record then expires.
 *
 * @since 1.4
 */
@Slf4j
public class PgconfigLockProvider implements LockProvider {
    private static final Logger LOGGER = Logging.getLogger(PgconfigLockProvider.class);

    static final int MAX_ATTEMPTS = 10;
    static final long INITIAL_BACKOFF_MS = 500;
    static final long MAX_BACKOFF_MS = 10_000;

    @FunctionalInterface
    interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }

    private JdbcLockRegistry registry;

    Sleeper sleeper = Thread::sleep;

    public PgconfigLockProvider(JdbcLockRegistry registry) {
        Objects.requireNonNull(registry);
        this.registry = registry;
    }

    @Override
    public Lock acquire(String path) {
        Objects.requireNonNull(path);
        log.debug("Acquiring lock on {}", path);

        long backoff = INITIAL_BACKOFF_MS;
        for (int attempt = 1; ; attempt++) {
            java.util.concurrent.locks.Lock lock = registry.obtain(path);
            try {
                lock.lock();
                log.debug("Acquired lock on {}", path);
                return new LockAdapter(path, lock);
            } catch (DataAccessException | TransactionException e) {
                if (attempt >= MAX_ATTEMPTS) {
                    throw e;
                }
                log.warn(
                        "Unable to acquire lock on {} (attempt {}), retrying in {}ms: {}",
                        path,
                        attempt,
                        backoff,
                        e.getMessage());
                try {
                    sleeper.sleep(backoff);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    e.addSuppressed(ie);
                    throw e;
                }
                backoff = Math.min(backoff * 2, MAX_BACKOFF_MS);
            }
        }
    }

    /** Adapts a {@link java.util.concurrent.locks.Lock} as a {@link org.geoserver.platform.resource.Resource.Lock} */
    private static class LockAdapter implements Lock {

        private String key;
        private java.util.concurrent.locks.Lock lock;
        private boolean released;

        public LockAdapter(String key, java.util.concurrent.locks.Lock lock) {
            Objects.requireNonNull(lock);
            this.key = key;
            this.lock = lock;
        }

        @Override
        public void release() {
            if (!released) {
                released = true;
                if (LOGGER.isLoggable(Level.FINER)) {
                    LOGGER.finer("Releasing lock on " + key);
                }
                try {
                    this.lock.unlock();
                } catch (DataAccessException | TransactionException | ConcurrentModificationException e) {
                    log.warn(
                            "Unable to release lock on {}, its record will be removed once expired: {}",
                            key,
                            e.getMessage());
                    return;
                }
                if (LOGGER.isLoggable(Level.FINE)) {
                    LOGGER.fine("Released lock on " + key);
                }
            }
        }
    }
}
