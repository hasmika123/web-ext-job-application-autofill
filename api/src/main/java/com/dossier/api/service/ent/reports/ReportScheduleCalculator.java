package com.dossier.api.service.ent.reports;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.time.temporal.TemporalAdjusters;
import java.util.Locale;

/**
 * Computes the next UTC occurrence of a saved report schedule. The schedule columns use ISO weekday numbers for weekly rows and a day of month for monthly rows;
 * the returned occurrence is always strictly after the supplied instant, so a retry cannot run the same occurrence twice.
 */
public final class ReportScheduleCalculator {

    private ReportScheduleCalculator() {}

    /** Returns {@code null} for an unscheduled definition and the next UTC occurrence for a weekly or monthly definition. */
    public static Instant nextRun(String frequency, Integer day, String time, Instant after) {
        if (after == null) throw new IllegalArgumentException("Report schedule reference instant is required");
        String normalized = frequency == null ? "" : frequency.strip().toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case "NONE" -> null;
            case "WEEKLY" -> nextWeekly(day, parseTime(time), after);
            case "MONTHLY" -> nextMonthly(day, parseTime(time), after);
            default -> throw new IllegalArgumentException("Unsupported report schedule frequency: " + frequency);
        };
    }

    private static Instant nextWeekly(Integer day, LocalTime time, Instant after) {
        if (day == null || day < 1 || day > 7) throw new IllegalArgumentException("Weekly report day must be between 1 and 7");
        LocalDate reference = after.atOffset(ZoneOffset.UTC).toLocalDate();
        LocalDate candidateDate = reference.with(TemporalAdjusters.nextOrSame(java.time.DayOfWeek.of(day)));
        Instant candidate = candidateDate.atTime(time).toInstant(ZoneOffset.UTC);
        return candidate.isAfter(after) ? candidate : candidateDate.plusWeeks(1).atTime(time).toInstant(ZoneOffset.UTC);
    }

    private static Instant nextMonthly(Integer day, LocalTime time, Instant after) {
        if (day == null || day < 1 || day > 31) throw new IllegalArgumentException("Monthly report day must be between 1 and 31");
        YearMonth month = YearMonth.from(after.atOffset(ZoneOffset.UTC));
        for (int i = 0; i < 2; i++) {
            int actualDay = Math.min(day, month.lengthOfMonth());
            Instant candidate = month.atDay(actualDay).atTime(time).toInstant(ZoneOffset.UTC);
            if (candidate.isAfter(after)) return candidate;
            month = month.plusMonths(1);
        }
        throw new IllegalStateException("Could not find the next monthly report occurrence");
    }

    private static LocalTime parseTime(String value) {
        if (value == null || !value.matches("\\d{2}:\\d{2}")) throw new IllegalArgumentException("Report schedule time must be HH:mm");
        try {
            return LocalTime.parse(value);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("Report schedule time must be HH:mm", e);
        }
    }
}
