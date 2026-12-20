package com.dossier.api.service.entitlement;

import com.dossier.api.service.ent.authz.AuthzOperation;

/**
 * One organization or personal entitlement question. Organization callers use
 * {@link EntitlementContext.Org}; personal callers remain on the existing
 * personal entitlement APIs until their migration story is complete.
 */
public record EntitlementRequest(
    EntitlementContext context,
    String featureKey,
    long quantity,
    String idempotencyKey,
    String referenceType,
    Long referenceId,
    String permissionKey,
    AuthzOperation operation
) {
    public EntitlementRequest(
        EntitlementContext context,
        String featureKey,
        long quantity,
        String idempotencyKey,
        String referenceType,
        Long referenceId,
        String permissionKey
    ) {
        this(context, featureKey, quantity, idempotencyKey, referenceType, referenceId, permissionKey, AuthzOperation.WRITE);
    }

    public EntitlementRequest {
        if (operation == null) operation = AuthzOperation.WRITE;
    }
}
