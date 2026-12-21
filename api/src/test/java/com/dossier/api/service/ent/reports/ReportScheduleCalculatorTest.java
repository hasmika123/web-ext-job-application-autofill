package com.dossier.api.service.ent.reports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class ReportScheduleCalculatorTest {

    private static final Instant SUNDAY = Instant.parse("2026-12-20T08:00:00Z");

    @Test
    void findsTheNextWeeklyOccurrenceInUtc() {
        assertThat(ReportScheduleCalculator.nextRun("WEEKLY", 1, "09:00", SUNDAY))
            .isEqualTo(Instant.parse("2026-12-21T09:00:00Z"));
    }

    @Test
    void movesAnExactWeeklyOccurrenceToTheFollowingWeek() {
        Instant mondayMorning = Instant.parse("2026-12-21T09:00:00Z");

        assertThat(ReportScheduleCalculator.nextRun("WEEKLY", 1, "09:00", mondayMorning))
            .isEqualTo(Instant.parse("2026-12-28T09:00:00Z"));
    }

    @Test
    void findsTheNextMonthlyOccurrence() {
        assertThat(ReportScheduleCalculator.nextRun("MONTHLY", 10, "14:15", Instant.parse("2026-12-09T14:16:00Z")))
            .isEqualTo(Instant.parse("2026-12-10T14:15:00Z"));
    }

    @Test
    void clampsAThirtyFirstScheduleToTheLastDayOfShortMonths() {
        assertThat(ReportScheduleCalculator.nextRun("MONTHLY", 31, "09:00", Instant.parse("2026-01-31T08:00:00Z")))
            .isEqualTo(Instant.parse("2026-02-28T09:00:00Z"));
    }

    @Test
    void unscheduledReportsHaveNoNextOccurrence() {
        assertThat(ReportScheduleCalculator.nextRun("NONE", null, null, SUNDAY)).isNull();
    }

    @Test
    void rejectsIncompleteOrUnknownSchedules() {
        assertThatThrownBy(() -> ReportScheduleCalculator.nextRun("WEEKLY", 0, "09:00", SUNDAY))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("Weekly report day must be between 1 and 7");
        assertThatThrownBy(() -> ReportScheduleCalculator.nextRun("MONTHLY", 32, "09:00", SUNDAY))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("Monthly report day must be between 1 and 31");
        assertThatThrownBy(() -> ReportScheduleCalculator.nextRun("DAILY", 1, "09:00", SUNDAY))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("Unsupported report schedule frequency: DAILY");
    }
}
