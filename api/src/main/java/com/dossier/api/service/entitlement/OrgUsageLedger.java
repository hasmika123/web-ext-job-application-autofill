package com.dossier.api.service.entitlement;

import java.time.Instant;

/** Generic organization reservation contract used by the entitlement engine. */
public interface OrgUsageLedger {
    enum Status {
        RESERVED,
        EXISTING,
        ALREADY_RELEASED,
        ALLOWANCE_EXHAUSTED
    }

    record Request(
        Long orgId,
        Long beneficiaryMemberId,
        Long beneficiaryProfileId,
        Long actorMemberId,
        String actorLogin,
        String beneficiaryLogin,
        String featureKey,
        String unit,
        long quantity,
        long allowance,
        String periodKey,
        Instant periodStartAt,
        Instant periodEndAt,
        String idempotencyKey,
        String referenceType,
        Long referenceId,
        Instant now,
        long ttlSeconds
    ) {
        public Request {
            if (orgId == null || beneficiaryMemberId == null || beneficiaryProfileId == null) throw new IllegalArgumentException("usage identity is required");
            if (quantity < 1 || allowance < 0) throw new IllegalArgumentException("usage quantity or allowance is invalid");
            if (featureKey == null || featureKey.isBlank() || periodKey == null || periodKey.isBlank()) throw new IllegalArgumentException("usage feature and period are required");
            if (idempotencyKey == null || idempotencyKey.isBlank()) throw new IllegalArgumentException("usage idempotency key is required");
            if (now == null || ttlSeconds < 1) throw new IllegalArgumentException("usage time or ttl is invalid");
        }
    }

    record Reservation(Long id, Status status, long reservedQuantity, long used, long allowance, String periodKey) {
        public boolean allowed() {
            return status == Status.RESERVED || status == Status.EXISTING;
        }

        public boolean newlyReserved() {
            return status == Status.RESERVED;
        }
    }

    Reservation reserve(Request request);

    void commit(Long orgId, Long reservationId, long actualQuantity, Instant now);

    void release(Long orgId, Long reservationId, String reason, Instant now);
}
