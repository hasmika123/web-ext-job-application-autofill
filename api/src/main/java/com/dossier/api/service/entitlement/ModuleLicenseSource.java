package com.dossier.api.service.entitlement;

import java.time.Instant;

/** Optional X5.11 source for a live organization-level module license. */
public interface ModuleLicenseSource {
    boolean hasLiveLicense(Long orgId, String moduleKey, Instant now);
}
