package com.dossier.api.service.entitlement;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/** The non-throwing result of an entitlement check. */
public record EntitlementDecision(
    boolean allowed,
    ReasonCode reasonCode,
    Map<String, Object> details,
    Long allowance,
    Long remaining,
    Instant resetsAt,
    Long reservationId,
    EntitlementSet.AiBudgetWindow aiWindow
) {
    /** Request attribute populated by the org interceptor for feature handlers. */
    public static final String ATTRIBUTE = "com.dossier.api.entitlement.decision";

    public EntitlementDecision {
        details = details == null ? Map.of() : Map.copyOf(new LinkedHashMap<>(details));
    }

    public static EntitlementDecision allow(Long allowance, Long remaining, Instant resetsAt, Long reservationId) {
        return new EntitlementDecision(true, null, Map.of(), allowance, remaining, resetsAt, reservationId, null);
    }

    public static EntitlementDecision deny(ReasonCode reason, Map<String, Object> details) {
        return new EntitlementDecision(false, reason, details, null, null, null, null, null);
    }
}
