package com.dossier.api.service.entitlement;

/** Step-10 seam. X5.6 supplies the data-share default; X7.6 can replace it with per-feature consent. */
public interface ConsentGate {
    boolean allows(Long orgId, Long beneficiaryMemberId, Long actorMemberId, String consentKind);
}
