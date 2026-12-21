package com.dossier.api.service.entitlement;

import com.dossier.api.service.ent.authz.AuthzReason;

/** Stable reason codes returned by the entitlement boundary. */
public enum ReasonCode {
    TENANT_UNKNOWN(1, 404),
    TENANT_MISMATCH(1, 404),
    NOT_MEMBER(2, 404),
    ORG_INACTIVE(3, 404),
    ORG_STATE(3, 409),
    PERMISSION_DENIED(4, 404),
    OUT_OF_SCOPE(5, 404),
    MODULE_OFF(6, 404),
    FEATURE_NOT_LICENSED(7, 402),
    FEATURE_ALLOWANCE_EXHAUSTED(8, 402),
    IDEMPOTENCY_KEY_REQUIRED(8, 400),
    NOT_ASSIGNED(9, 404),
    CONSENT_REQUIRED(10, 403),
    SUBSCRIPTION_STATE(11, 402),
    INTEGRATION_REQUIRED(7, 409),
    AI_BUDGET_EXHAUSTED(8, 402),
    PRO_REQUIRED(7, 402),
    RESUME_LIMIT(8, 402);

    private final int step;
    private final int httpStatus;

    ReasonCode(int step, int httpStatus) {
        this.step = step;
        this.httpStatus = httpStatus;
    }

    public int step() {
        return step;
    }

    public int httpStatus() {
        return httpStatus;
    }

    public static ReasonCode from(AuthzReason reason) {
        if (reason == null) return null;
        return valueOf(reason.name());
    }
}
