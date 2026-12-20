package com.dossier.api.service.jobs;

import com.dossier.api.domain.JobSource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Deterministic, conservative enrichment and quality flags for public job postings. */
final class JobPostingQuality {

    static final int MIN_DESCRIPTION_CHARS = 200;

    record Salary(Integer min, Integer max, String currency, String period) {}

    private static final Pattern CURRENCY = Pattern.compile("(?i)C\\$|A\\$|NZ\\$|MX\\$|S\\$|R\\$|[$£€₹]|\\b(?:USD|GBP|EUR|CAD|AUD|INR|NZD|SGD|BRL|MXN|ZAR|CHF|SEK|JPY|CNY)\\b");
    private static final Pattern NUMBER = Pattern.compile("(\\d{1,3}(?:,\\d{3})+(?:\\.\\d+)?|\\d+(?:\\.\\d+)?)\\s*([kK])?\\b");
    private static final Pattern PERIOD = Pattern.compile(
        "(?i)(?:per|/|an?)\\s?(?:year|annum|yr|hour|hr|month|mo|week|wk|day)\\b|annually|hourly|monthly|weekly|daily"
    );
    private static final Pattern AGENCY = Pattern.compile("(?i)\\b(?:staffing|recruiting agency|recruiter agency|talent partner)\\b");

    private JobPostingQuality() {}

    /** Parses only a salary with an explicit currency or pay period; a bare number is ignored. */
    static Salary salary(String text) {
        if (text == null || text.isBlank()) return null;
        String t = text.replace('\u00a0', ' ').replaceAll("\\s+", " ").trim();
        String currency = currency(t);
        String period = period(t);
        if (currency == null && period == null) return null;

        List<Integer> values = new ArrayList<>(2);
        Matcher numbers = NUMBER.matcher(t);
        while (numbers.find() && values.size() < 2) {
            BigDecimal value;
            try {
                value = new BigDecimal(numbers.group(1).replace(",", ""));
                if (numbers.group(2) != null) value = value.multiply(BigDecimal.valueOf(1000));
                value = value.setScale(0, RoundingMode.HALF_UP);
                if (value.signum() <= 0 || value.compareTo(BigDecimal.valueOf(Integer.MAX_VALUE)) > 0) continue;
            } catch (NumberFormatException e) {
                continue;
            }
            values.add(value.intValue());
        }
        if (values.isEmpty()) return null;
        Integer min = values.get(0);
        Integer max = values.size() > 1 ? values.get(1) : null;
        if (max != null && max < min) {
            int swap = min;
            min = max;
            max = swap;
        }
        return new Salary(min, max, currency, period);
    }

    static Integer seniority(String title) {
        int value = MatchPreferences.Seniority.of(title);
        return value == MatchPreferences.Seniority.UNKNOWN ? null : value;
    }

    static List<String> flags(JobSource source, String title, String description) {
        List<String> flags = new ArrayList<>(2);
        if ((source != null && source.isAgency()) || AGENCY.matcher(title == null ? "" : title).find()) flags.add("AGENCY");
        if (description == null || description.trim().length() < MIN_DESCRIPTION_CHARS) flags.add("NO_DESCRIPTION");
        return List.copyOf(flags);
    }

    /** Quality gates used by matching; searchable rows can still carry these flags for review. */
    static boolean isMatchable(String qualityFlags) {
        if (qualityFlags == null || qualityFlags.isBlank()) return true;
        Set<String> blocked = Set.of("AGENCY", "NO_DESCRIPTION", "STALE_REPOST");
        for (String flag : qualityFlags.split(",")) {
            String value = flag.trim();
            if (blocked.contains(value) || value.startsWith("DUPLICATE_OF:")) return false;
        }
        return true;
    }

    private static String currency(String text) {
        Matcher m = CURRENCY.matcher(text);
        if (!m.find()) return null;
        return switch (m.group().toUpperCase(Locale.ROOT)) {
            case "$", "USD" -> "USD";
            case "£", "GBP" -> "GBP";
            case "€", "EUR" -> "EUR";
            case "C$", "CAD" -> "CAD";
            case "A$", "AUD" -> "AUD";
            case "NZ$", "NZD" -> "NZD";
            case "₹", "INR" -> "INR";
            case "S$", "SGD" -> "SGD";
            case "R$", "BRL" -> "BRL";
            case "MX$", "MXN" -> "MXN";
            case "ZAR", "CHF", "SEK", "JPY", "CNY" -> m.group().toUpperCase(Locale.ROOT);
            default -> null;
        };
    }

    private static String period(String text) {
        String value = text.toLowerCase(Locale.ROOT);
        if (value.matches(".*(?:per|/|an?)\\s?(?:year|annum|yr)\\b.*") || value.contains("annually")) return "YEAR";
        if (value.matches(".*(?:per|/|an?)\\s?(?:hour|hr)\\b.*") || value.contains("hourly")) return "HOUR";
        if (value.matches(".*(?:per|/|an?)\\s?(?:month|mo)\\b.*") || value.contains("monthly")) return "MONTH";
        if (value.matches(".*(?:per|/|an?)\\s?(?:week|wk)\\b.*") || value.contains("weekly")) return "WEEK";
        if (value.matches(".*(?:per|/|an?)\\s?day\\b.*") || value.contains("daily")) return "DAY";
        return PERIOD.matcher(text).find() ? "YEAR" : null;
    }
}
