package com.dossier.api.service.jobs;

import com.dossier.api.service.privacy.JobLeaseService;
import java.time.Duration;
import java.time.Instant;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * When the job-board read runs (Phase 13.6a): nightly at {@code dossier.jobs.fetch-cron} (UTC) when
 * {@code dossier.jobs.enabled}, or on demand from the admin page. The on-demand run is async — a
 * full read takes a few minutes — and runs even with the nightly switch off, so an admin can try it
 * on prod before turning it on.
 */
@Component
public class JobIngestScheduler {

    private static final String LEASE_NAME = "jobs:ingest";
    private static final Duration LEASE_TTL = Duration.ofMinutes(30);

    private final JobIngestService ingest;
    private final JobBoardProperties props;
    private final JobLeaseService leases;

    public JobIngestScheduler(JobIngestService ingest, JobBoardProperties props, JobLeaseService leases) {
        this.ingest = ingest;
        this.props = props;
        this.leases = leases;
    }

    @Scheduled(cron = "${dossier.jobs.fetch-cron:0 0 2 * * *}", zone = "UTC")
    public void nightly() {
        if (props.isEnabled()) runWithLease();
    }

    @Async
    public void runNow() {
        runWithLease();
    }

    private void runWithLease() {
        leases.withLease(
            LEASE_NAME,
            LEASE_TTL,
            Instant.now(),
            ingest::run,
            summary -> summary == null ? "skipped-local" : "boards=" + summary.boardsRead() + ",failed=" + summary.boardsFailed()
        );
    }
}
