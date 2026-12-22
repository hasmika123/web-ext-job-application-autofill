package com.dossier.api.service.ent;

import java.util.Arrays;
import java.util.Locale;

/** The only data shapes a platform support grant may ever expose (Enterprise V2 X6.17). */
public enum AdminBreakGlassProjection {
    ORG_SUMMARY("org-summary"),
    MEMBERS("members"),
    LICENSES_USAGE("licenses-usage"),
    HOSTNAMES("hostnames"),
    AUDIT_TAIL("audit-tail");

    private final String wireValue;

    AdminBreakGlassProjection(String wireValue) {
        this.wireValue = wireValue;
    }

    public String wireValue() {
        return wireValue;
    }

    public static AdminBreakGlassProjection parse(String raw) {
        if (raw == null || raw.isBlank()) throw new IllegalArgumentException("projection is required");
        String value = raw.strip().toLowerCase(Locale.ROOT);
        return Arrays.stream(values()).filter(p -> p.wireValue.equals(value)).findFirst().orElseThrow(() -> new IllegalArgumentException("unsupported projection"));
    }
}
