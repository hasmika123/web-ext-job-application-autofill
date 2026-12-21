package com.dossier.api.service.ent.reports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.dossier.api.repository.org.OrganizationRepository;
import com.dossier.api.service.privacy.JobLeaseService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

class ReportScheduleJobTest {

    @Test
    void runsDueReportsForEachOrganizationUnderTheLease() {
        JobLeaseService leases = mock(JobLeaseService.class);
        OrganizationRepository organizations = mock(OrganizationRepository.class);
        ReportLibraryService reports = mock(ReportLibraryService.class);
        Instant now = Instant.parse("2026-12-20T02:00:00Z");
        when(organizations.findAllOrgIds()).thenReturn(List.of(7L, 8L));
        when(reports.runDue(eq(7L), eq(now))).thenReturn(new ReportLibraryService.RunPass(1, 0));
        when(reports.runDue(eq(8L), eq(now))).thenReturn(new ReportLibraryService.RunPass(0, 1));
        when(leases.withLease(eq(ReportScheduleJob.LEASE), any(), eq(now), any(), any())).thenAnswer(invocation -> {
            java.util.function.Supplier<ReportLibraryService.RunPass> work = invocation.getArgument(3);
            return java.util.Optional.of(work.get());
        });

        ReportScheduleJob job = new ReportScheduleJob(leases, reports, organizations, Clock.fixed(now, ZoneOffset.UTC));

        assertThat(job.runOnce(now)).get().extracting(ReportLibraryService.RunPass::completed, ReportLibraryService.RunPass::failed).containsExactly(1, 1);
    }
}
