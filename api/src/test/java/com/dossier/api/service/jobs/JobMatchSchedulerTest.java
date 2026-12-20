package com.dossier.api.service.jobs;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dossier.api.service.JobMatchService;
import com.dossier.api.service.privacy.JobLeaseService;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class JobMatchSchedulerTest {

    private final JobMatchService matches = mock(JobMatchService.class);
    private final JobBoardProperties props = new JobBoardProperties();
    private final JobLeaseService leases = mock(JobLeaseService.class);
    private JobMatchScheduler scheduler;

    @BeforeEach
    void setUp() {
        scheduler = new JobMatchScheduler(matches, props, leases);
    }

    @Test
    void aSecondInstanceHoldingTheLeaseSkipsTheNightlyMatchRun() {
        props.setEnabled(true);
        when(leases.withLease(anyString(), any(Duration.class), any(Instant.class), any(Supplier.class), any(Function.class)))
            .thenReturn(Optional.empty());

        scheduler.nightly();

        verify(leases).withLease(eq("jobs:matching"), any(Duration.class), any(Instant.class), any(Supplier.class), any(Function.class));
        verify(matches, never()).runAll();
    }

    @Test
    void anAcquiredLeaseRunsTheAdminMatchRun() {
        runWorkImmediately();

        scheduler.runNow();

        verify(leases).withLease(eq("jobs:matching"), any(Duration.class), any(Instant.class), any(Supplier.class), any(Function.class));
        verify(matches).runAll();
    }

    @Test
    void switchingOnMatchingStillRunsOnlyThatUser() {
        scheduler.onSwitchedOn(new JobMatchService.MatchRequested(17L));

        verify(matches).matchOne(17L);
    }

    @SuppressWarnings("unchecked")
    private void runWorkImmediately() {
        when(leases.withLease(anyString(), any(Duration.class), any(Instant.class), any(Supplier.class), any(Function.class))).thenAnswer(invocation -> {
            Supplier<Object> work = invocation.getArgument(3);
            return Optional.ofNullable(work.get());
        });
    }
}
