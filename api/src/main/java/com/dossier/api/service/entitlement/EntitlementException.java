package com.dossier.api.service.entitlement;

import java.util.LinkedHashMap;
import java.util.Map;

/** Business refusal raised by {@code require}; callers that need a non-throwing path use {@code check}. */
public class EntitlementException extends RuntimeException {

    private final ReasonCode reasonCode;
    private final Map<String, Object> details;

    public EntitlementException(ReasonCode reasonCode, Map<String, Object> details) {
        super(reasonCode == null ? "Entitlement refused" : reasonCode.name());
        this.reasonCode = reasonCode;
        this.details = details == null ? Map.of() : Map.copyOf(new LinkedHashMap<>(details));
    }

    public ReasonCode reasonCode() {
        return reasonCode;
    }

    public Map<String, Object> details() {
        return details;
    }
}
