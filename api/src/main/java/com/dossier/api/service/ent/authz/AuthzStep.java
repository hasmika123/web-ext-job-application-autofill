package com.dossier.api.service.ent.authz;

import com.dossier.api.domain.enumeration.PermissionScope;
import com.dossier.api.service.org.OrgMembership;
import java.util.Map;
import java.util.Optional;

/**
 * An optional hook for one of the steps {@link AuthorizationService} does not implement itself: 6 (module availability), 7
 * (beneficiary feature entitlement), 8 (allowance), 10 (consent / delegated authority) and 11 (subscription state). The
 * production feature path is owned by
 * {@link com.dossier.api.service.entitlement.OrganizationEntitlementService}, which must reserve usage before step 9 and
 * release it when a later step refuses. It therefore does not register duplicate hooks here. Direct callers may still
 * provide hooks (as the contract tests do); the service runs them in step order and applies the skip rules of 05 section 2.
 */
public interface AuthzStep {
    /** Which step this hook implements: 6, 7, 8, 10 or 11 (anything else fails the application start). */
    int step();

    /** Empty = this step passes. */
    Optional<AuthzReason> check(Context context);

    /**
     * What a hook may look at: the request, the resolved caller, the scope they hold each permission at and the beneficiary
     * (the actor's own id for SELF).
     */
    record Context(AuthzRequest request, OrgMembership actor, Map<String, PermissionScope> scopes, Long beneficiaryMemberId) {}
}
