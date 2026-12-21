package com.dossier.api.service.entitlement;

/** Optional handler result metadata used by {@code UsageCommitAdvice}. */
public record UsageOutcome(long actualQuantity) {
    public static final String ATTRIBUTE = "com.dossier.api.entitlement.usageOutcome";

    public UsageOutcome {
        if (actualQuantity < 0) throw new IllegalArgumentException("actual usage cannot be negative");
    }
}
