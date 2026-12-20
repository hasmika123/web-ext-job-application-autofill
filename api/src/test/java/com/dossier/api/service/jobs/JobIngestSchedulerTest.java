package com.dossier.api.service.jobs;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.dossier.api.service.privacy.JobLeaseService;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class JobIngestSchedulerTest {

    private final JobIngestService ingest = mock(JobIngestService.class);
    private final JobBoardProperties props = new JobBoardProperties();
    private final JobLeaseService leases = mock(JobLeaseService.class);
    private JobIngestScheduler scheduler;

    @BeforeEach
    void setUp() {
        scheduler = new JobIngestScheduler(ingest, props, leases);
    }

    @Test
    void aDisabledNightlyRunDoesNotTakeTheLease() {
        props.setEnabled(false);

        scheduler.nightly();

        verifyNoInteractions(leases, ingest);
    }

    @Test
    void aSecondInstanceHoldingTheLeaseSkipsIngestion() {
        props.setEnabled(true);
        when(leases.withLease(anyString(), any(Duration.class), any(Instant.class), any(Supplier.class), any(Function.class)))
            .thenReturn(Optional.empty());

        scheduler.nightly();

        verify(leases).withLease(eq("jobs:ingest"), any(Duration.class), any(Instant.class), any(Supplier.class), any(Function.class));
        verify(ingest, never()).run();
    }

    @Test
    void anAcquiredLeaseRunsAdminIngestionToo() {
        runWorkImmediately();

        scheduler.runNow();

        verify(leases).withLease(eq("jobs:ingest"), any(Duration.class), any(Instant.class), any(Supplier.class), any(Function.class));
        verify(ingest).run();
    }

    @SuppressWarnings("unchecked")
    private void runWorkImmediately() {
        when(leases.withLease(anyString(), any(Duration.class), any(Instant.class), any(Supplier.class), any(Function.class))).thenAnswer(invocation -> {
            Supplier<Object> work = invocation.getArgument(3);
            return Optional.ofNullable(work.get());
        });
    }
}
