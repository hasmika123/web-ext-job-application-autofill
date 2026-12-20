package com.dossier.api.service.jobs;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The shared, deterministic skill-overlap calculation used by job matching, discovery and match details.
 * Required skills keep their original spelling and order; comparison is trimmed and case-insensitive.
 */
public record SkillOverlap(List<String> required, List<String> matched, List<String> missing) {

    public SkillOverlap {
        required = List.copyOf(required == null ? List.of() : required);
        matched = List.copyOf(matched == null ? List.of() : matched);
        missing = List.copyOf(missing == null ? List.of() : missing);
    }

    /** Null when the job lists no usable skills. */
    public Integer pct() {
        return required.isEmpty() ? null : (int) Math.round(100.0 * matched.size() / required.size());
    }

    public static SkillOverlap of(Collection<String> required, Collection<String> have) {
        Set<String> mine = new LinkedHashSet<>();
        if (have != null) {
            for (String skill : have) {
                if (skill != null && !skill.isBlank()) mine.add(normalize(skill));
            }
        }
        List<String> req = new ArrayList<>();
        List<String> ok = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        if (required != null) {
            for (String skill : required) {
                if (skill == null || skill.isBlank()) continue;
                req.add(skill);
                (mine.contains(normalize(skill)) ? ok : missing).add(skill);
            }
        }
        return new SkillOverlap(req, ok, missing);
    }

    public static boolean contains(Collection<String> have, String required) {
        if (required == null || required.isBlank() || have == null) return false;
        String wanted = normalize(required);
        for (String skill : have) if (skill != null && wanted.equals(normalize(skill))) return true;
        return false;
    }

    public static String normalize(String skill) {
        return skill == null ? "" : skill.strip().toLowerCase(Locale.ROOT);
    }
}
