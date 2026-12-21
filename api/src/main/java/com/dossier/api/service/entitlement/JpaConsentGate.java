package com.dossier.api.service.entitlement;

import com.dossier.api.domain.enumeration.ShareScope;
import com.dossier.api.repository.org.OrgFeatureConsentRepository;
import com.dossier.api.service.org.DataShareService;
import java.time.Clock;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * X7.6 step-10 implementation. FULL pairing remains the source for
 * {@code consent.act_for}; all other consent kinds are read from the live,
 * org-scoped per-feature consent rows without caching.
 */
@Service
@Transactional(readOnly = true)
public class JpaConsentGate implements ConsentGate {

    private final DataShareService dataShare;
    private final OrgFeatureConsentRepository consents;
    private final Clock clock;

    @Autowired
    public JpaConsentGate(DataShareService dataShare, OrgFeatureConsentRepository consents) {
        this(dataShare, consents, Clock.systemUTC());
    }

    JpaConsentGate(DataShareService dataShare, OrgFeatureConsentRepository consents, Clock clock) {
        this.dataShare = dataShare;
        this.consents = consents;
        this.clock = clock;
    }

    @Override
    public boolean allows(Long orgId, Long beneficiaryMemberId, Long actorMemberId, String consentKind) {
        if (orgId == null || beneficiaryMemberId == null || actorMemberId == null || consentKind == null || consentKind.isBlank()) return false;
        if (beneficiaryMemberId.equals(actorMemberId)) return true;

        // Enterprise-owned seats are managed by the organization itself; the
        // O5 decision keeps them fully visible without consultant consent.
        if (dataShare.isOrgsOwnAccount(orgId, beneficiaryMemberId)) return true;

        if (ConsentKinds.ACT_FOR.equals(consentKind)) return fullPairingNamesActor(orgId, beneficiaryMemberId, actorMemberId);

        Instant now = clock.instant();
        return consents.findByOrgIdAndMemberIdAndFeatureKeyAndRevokedAtIsNull(orgId, beneficiaryMemberId, consentKind).stream().anyMatch(row ->
            row.isLiveAt(now) && (row.getGrantedToMemberId() == null || actorMemberId.equals(row.getGrantedToMemberId()))
        );
    }

    private boolean fullPairingNamesActor(Long orgId, Long beneficiaryMemberId, Long actorMemberId) {
        if (dataShare.scopeOf(orgId, beneficiaryMemberId) != ShareScope.FULL) return false;
        return dataShare.viewOf(orgId, beneficiaryMemberId)
            .map(DataShareService.ShareView::fullToMemberId)
            .filter(actorMemberId::equals)
            .isPresent();
    }
}
