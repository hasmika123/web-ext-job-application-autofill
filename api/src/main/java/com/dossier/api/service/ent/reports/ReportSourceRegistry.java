package com.dossier.api.service.ent.reports;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** The built-in report source catalogue. Only sources with a real computation are marked available. */
@Component
public class ReportSourceRegistry {

    public record Source(String key, String family, String reportType, String label, List<String> metrics, boolean available) {}

    private static final List<Source> SOURCES = List.of(
        new Source(
            "pipeline_overview",
            "ADMIN",
            "RECRUITING",
            "Pipeline overview",
            List.of("Active consultants", "Applications", "Interviews", "Placements", "Time to first submission"),
            true
        )
    );

    public List<Source> all() {
        return SOURCES;
    }

    public List<Source> forFamily(String family) {
        if (family == null || family.isBlank()) return all();
        String wanted = family.strip().toUpperCase(Locale.ROOT);
        return SOURCES.stream().filter(s -> s.family().equals(wanted)).toList();
    }

    public Optional<Source> find(String key) {
        return SOURCES.stream().filter(s -> s.key().equals(key)).findFirst();
    }
}
