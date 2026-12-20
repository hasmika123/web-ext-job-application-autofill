package com.dossier.api.service.jobs;

import static org.assertj.core.api.Assertions.assertThat;

import com.dossier.api.domain.JobSource;
import org.junit.jupiter.api.Test;

class JobPostingQualityTest {

    @Test
    void extractsAnExplicitAnnualSalaryRange() {
        JobPostingQuality.Salary salary = JobPostingQuality.salary("Expected pay range: $120k - $150k per year.");

        assertThat(salary).isEqualTo(new JobPostingQuality.Salary(120_000, 150_000, "USD", "YEAR"));
    }

    @Test
    void extractsAnHourlyRangeAndNormalizesItsOrder() {
        JobPostingQuality.Salary salary = JobPostingQuality.salary("Pay: $30-$25/hr");

        assertThat(salary).isEqualTo(new JobPostingQuality.Salary(25, 30, "USD", "HOUR"));
    }

    @Test
    void storesTitleSeniorityOnlyWhenTheTitleStatesIt() {
        assertThat(JobPostingQuality.seniority("Senior Backend Engineer")).isEqualTo(MatchPreferences.Seniority.SENIOR);
        assertThat(JobPostingQuality.seniority("Backend Engineer")).isNull();
    }

    @Test
    void marksShortDescriptionsAndStaffingAgencySources() {
        JobSource source = new JobSource("greenhouse", "acme", "Acme", JobSource.SEED);
        source.setAgency(true);

        assertThat(JobPostingQuality.flags(source, "Backend Engineer", "Too short")).containsExactly("AGENCY", "NO_DESCRIPTION");
    }

    @Test
    void marksRecruitingAgencyLanguageWithoutMarkingNormalRecruiterRoles() {
        JobSource source = new JobSource("greenhouse", "acme", "Acme", JobSource.SEED);
        String description = "A full posting description that is long enough to pass the quality gate. " + "x".repeat(200);

        assertThat(JobPostingQuality.flags(source, "Senior Engineer - Recruiting Agency", description))
            .containsExactly("AGENCY");
        assertThat(JobPostingQuality.flags(source, "Technical Recruiter", description))
            .isEmpty();
    }

    @Test
    void qualityFlagsBlockLowQualityRowsFromMatchingButKeepThemSearchable() {
        assertThat(JobPostingQuality.isMatchable(null)).isTrue();
        assertThat(JobPostingQuality.isMatchable("AGENCY")).isFalse();
        assertThat(JobPostingQuality.isMatchable("NO_DESCRIPTION")).isFalse();
        assertThat(JobPostingQuality.isMatchable("STALE_REPOST")).isFalse();
        assertThat(JobPostingQuality.isMatchable("DUPLICATE_OF:42")).isFalse();
        assertThat(JobPostingQuality.isMatchable("AGENCY,NO_DESCRIPTION")).isFalse();
    }
}
