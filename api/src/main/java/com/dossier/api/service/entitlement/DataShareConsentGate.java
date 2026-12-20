package com.dossier.api.service.entitlement;

import com.dossier.api.domain.enumeration.ShareScope;
import com.dossier.api.service.org.DataShareService;
import org.springframework.stereotype.Service;

/** Temporary X5.6 default: only a live FULL data-share pairing names an acting member. */
@Service
public class DataShareConsentGate implements ConsentGate {

    private final DataShareService dataShare;

    public DataShareConsentGate(DataShareService dataShare) {
        this.dataShare = dataShare;
    }

    @Override
    public boolean allows(Long orgId, Long beneficiaryMemberId, Long actorMemberId, String consentKind) {
        if (!ConsentKinds.ACT_FOR.equals(consentKind) || orgId == null || beneficiaryMemberId == null || actorMemberId == null) return false;
        if (beneficiaryMemberId.equals(actorMemberId)) return true;
        return dataShare.scopeOf(orgId, beneficiaryMemberId) == ShareScope.FULL
            && dataShare.viewOf(orgId, beneficiaryMemberId).map(v -> actorMemberId.equals(v.fullToMemberId())).orElse(false);
    }
}
