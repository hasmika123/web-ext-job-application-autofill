package com.dossier.api.service.entitlement;

import com.dossier.api.repository.ent.billing.OrgModuleLicenseRepository;
import java.time.Instant;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/** Reads the live X5.11 module-license rows used by {@link FlagModuleGate}. */
@Service
public class JpaModuleLicenseSource implements ModuleLicenseSource {

    private static final List<String> LIVE_STATUSES = List.of("ACTIVE", "CANCEL_AT_PERIOD_END");

    private final OrgModuleLicenseRepository licenses;

    @Autowired
    public JpaModuleLicenseSource(OrgModuleLicenseRepository licenses) {
        this.licenses = licenses;
    }

    @Override
    public boolean hasLiveLicense(Long orgId, String moduleKey, Instant now) {
        if (orgId == null || moduleKey == null || moduleKey.isBlank() || now == null) return false;
        return !licenses.findLiveByOrgIdAndModuleKey(orgId, moduleKey, LIVE_STATUSES, now).isEmpty();
    }
}
