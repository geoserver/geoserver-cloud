/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */

package org.geoserver.cloud.backend.pgconfig.resource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.integration.jdbc.lock.JdbcLockRegistry;
import org.springframework.integration.jdbc.lock.LockRepository;

/**
 * Tests {@link PgconfigLockProvider} survives database connection loss, as during a PostgreSQL
 * failover.
 */
class PgconfigLockProviderTest {

    private static final String PATH = "gwc/metatile/layer/EPSG:25832/21/1234_5678";

    private LockRepository repository;
    private PgconfigLockProvider provider;
    private List<Long> sleeps;

    @BeforeEach
    void setUp() {
        repository = mock(LockRepository.class);
        provider = new PgconfigLockProvider(new JdbcLockRegistry(repository));
        sleeps = new ArrayList<>();
        provider.sleeper = sleeps::add;
    }

    private static DataAccessResourceFailureException connectionLost() {
        return new DataAccessResourceFailureException(
                "terminating connection due to administrator command (SQLSTATE 57P01)");
    }

    @Test
    void acquireRetriesOnDatabaseConnectionLoss() {
        when(repository.acquire(anyString()))
                .thenThrow(connectionLost())
                .thenThrow(connectionLost())
                .thenThrow(connectionLost())
                .thenReturn(true);

        assertThat(provider.acquire(PATH)).isNotNull();
        verify(repository, times(4)).acquire(anyString());
        assertThat(sleeps).containsExactly(500L, 1000L, 2000L);
    }

    @Test
    void acquireFailsAfterMaxAttempts() {
        when(repository.acquire(anyString())).thenThrow(connectionLost());

        assertThatThrownBy(() -> provider.acquire(PATH))
                .hasRootCauseInstanceOf(DataAccessResourceFailureException.class);
        verify(repository, times(PgconfigLockProvider.MAX_ATTEMPTS)).acquire(anyString());
        assertThat(sleeps).containsExactly(500L, 1000L, 2000L, 4000L, 8000L, 10000L, 10000L, 10000L, 10000L);
    }

    @Test
    void acquireFailsWhenInterruptedDuringBackOff() {
        when(repository.acquire(anyString())).thenThrow(connectionLost());
        provider.sleeper = millis -> {
            throw new InterruptedException();
        };

        assertThatThrownBy(() -> provider.acquire(PATH))
                .hasRootCauseInstanceOf(DataAccessResourceFailureException.class)
                .satisfies(e -> assertThat(e.getSuppressed()).anyMatch(InterruptedException.class::isInstance));
        // the interrupt flag is restored
        assertThat(Thread.interrupted()).isTrue();
        verify(repository, times(1)).acquire(anyString());
    }

    @Test
    void releaseDoesNotFailOnDatabaseConnectionLoss() {
        when(repository.acquire(anyString())).thenReturn(true);
        doThrow(connectionLost()).when(repository).delete(anyString());

        provider.acquire(PATH).release();

        // the local lock was released, so the database is asked again
        assertThat(provider.acquire(PATH)).isNotNull();
        verify(repository, times(2)).acquire(anyString());
    }
}
