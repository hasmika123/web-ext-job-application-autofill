package com.dossier.api.service.entitlement;

import java.time.Instant;

/** Step-6 module availability contract. */
public interface ModuleGate {
    boolean isOn(Long orgId, String moduleKey, Instant now);
}
