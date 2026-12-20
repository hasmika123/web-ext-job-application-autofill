package com.dossier.api.service.privacy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dossier.api.repository.privacy.JobLeaseRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

class JobLeaseServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-20T02:00:00Z");

    private final JobLeaseRepository repository = mock(JobLeaseRepository.class);
    private final PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
    private JobLeaseService service;

    @BeforeEach
    void setUp() {
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        service = new JobLeaseService(repository, transactionManager);
    }

    @Test
    void anAcquiredLeaseRunsWorkAndReleasesIt() {
        when(repository.acquire(eq("jobs:ingest"), any(String.class), eq(NOW), eq(NOW.plus(Duration.ofMinutes(30))))).thenReturn(1);
        AtomicBoolean ran = new AtomicBoolean();

        Optional<String> result = service.withLease(
            "jobs:ingest",
            Duration.ofMinutes(30),
            NOW,
            () -> {
                ran.set(true);
                return "done";
            },
            value -> value
        );

        assertThat(result).contains("done");
        assertThat(ran).isTrue();
        verify(repository).release(eq("jobs:ingest"), any(String.class), any(Instant.class), eq("done"));
    }

    @Test
    void aHeldLeaseDoesNotRunWorkOrReleaseAnotherInstanceLease() {
        when(repository.acquire(eq("jobs:ingest"), any(String.class), eq(NOW), eq(NOW.plus(Duration.ofMinutes(30))))).thenReturn(0);
        AtomicBoolean ran = new AtomicBoolean();

        Optional<String> result = service.withLease("jobs:ingest", Duration.ofMinutes(30), NOW, () -> {
            ran.set(true);
            return "done";
        }, value -> value);

        assertThat(result).isEmpty();
        assertThat(ran).isFalse();
        verify(repository, never()).release(any(), any(), any(), any());
    }
}
