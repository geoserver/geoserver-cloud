/* (c) 2023 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */

package org.geoserver.cloud.backend.pgconfig.resource;

import java.util.Objects;
import lombok.extern.slf4j.Slf4j;
import org.geoserver.platform.resource.LockProvider;
import org.geoserver.platform.resource.Resource.Lock;
import org.springframework.dao.DataAccessException;
import org.springframework.integration.support.locks.LockRegistry;
import org.springframework.transaction.TransactionException;

/**
 * Adapts a spring-integration-jdbc's {@link LockRegistry} to a GeoServer {@link LockProvider}
 *
 * <p>Of most interest here is using a {@link LockRegistry} backed by a {@link
 * org.springframework.integration.jdbc.lock.DefaultLockRepository} to provide distributed locking
 * on a clustered environment using the database to hold the locks.
 *
 * <p>The registry only retries transient data access errors, so acquiring a lock is retried with an
 * exponential back-off to survive a database failover or restart. Failing to release a lock is
 * logged instead of propagated, the protected work being done; the lock record then expires.
 *
 * @since 1.4
 */
@Slf4j
public class PgconfigLockProvider implements LockProvider {

    static final int MAX_ATTEMPTS = 10;
    static final long INITIAL_BACKOFF_MS = 500;
    static final long MAX_BACKOFF_MS = 10_000;

    @FunctionalInterface
    interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }

    private LockRegistry registry;

    Sleeper sleeper = Thread::sleep;

    public PgconfigLockProvider(LockRegistry registry) {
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

    private static class LockAdapter implements Lock {

        private final String path;
        private final java.util.concurrent.locks.Lock lock;
        private boolean released;

        LockAdapter(String path, java.util.concurrent.locks.Lock lock) {
            this.path = path;
            this.lock = lock;
        }

        @Override
        public void release() {
            if (released) {
                return;
            }
            released = true;
            try {
                lock.unlock();
                log.debug("Released lock on {}", path);
            } catch (DataAccessException | TransactionException e) {
                log.warn(
                        "Unable to release lock on {}, its record will be removed once expired: {}",
                        path,
                        e.getMessage());
            }
        }
    }
}
