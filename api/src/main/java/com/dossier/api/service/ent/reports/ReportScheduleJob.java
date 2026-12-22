package com.dossier.api.service.ent.reports;

import com.dossier.api.repository.org.OrganizationRepository;
import com.dossier.api.service.ent.TenantScoped;
import com.dossier.api.service.privacy.JobLeaseService;
import java.util.ArrayList;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Runs due saved reports once per hour, with the same database lease used by the other cross-instance jobs. */
@Component
public class ReportScheduleJob {

    static final String LEASE = "ent-report-schedule";
    static final Duration LEASE_TTL = Duration.ofMinutes(30);

    private final JobLeaseService leases;
    private final ReportLibraryService reports;
    private final OrganizationRepository organizations;
    private final Clock clock;

    @Autowired
    public ReportScheduleJob(JobLeaseService leases, ReportLibraryService reports, OrganizationRepository organizations) {
        this(leases, reports, organizations, Clock.systemUTC());
    }

    ReportScheduleJob(JobLeaseService leases, ReportLibraryService reports, OrganizationRepository organizations, Clock clock) {
        this.leases = leases;
        this.reports = reports;
        this.organizations = organizations;
        this.clock = clock;
    }

    @Scheduled(cron = "${dossier.ent.report-schedule-cron:0 0 * * * *}", zone = "UTC")
    public void scheduled() {
        runOnce(Instant.now(clock));
    }

    Optional<ReportLibraryService.RunPass> runOnce(Instant now) {
        return leases.withLease(LEASE, LEASE_TTL, now, () -> {
            var ids = new ArrayList<Long>();
            TenantScoped.unscoped(() -> ids.addAll(organizations.findAllOrgIds()));
            int completed = 0;
            int failed = 0;
            for (Long orgId : ids) {
                ReportLibraryService.RunPass pass = TenantScoped.get(orgId, () -> reports.runDue(orgId, now));
                completed += pass.completed();
                failed += pass.failed();
            }
            return new ReportLibraryService.RunPass(completed, failed);
        }, pass -> "completed=" + pass.completed() + ",failed=" + pass.failed());
    }
}
