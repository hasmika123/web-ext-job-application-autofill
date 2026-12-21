package com.dossier.api.service.entitlement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.dossier.api.domain.enumeration.ShareScope;
import com.dossier.api.domain.org.OrgFeatureConsent;
import com.dossier.api.repository.org.OrgFeatureConsentRepository;
import com.dossier.api.service.org.DataShareService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class JpaConsentGateTest {

    private static final long ORG = 7L;
    private static final long BENEFICIARY = 42L;
    private static final long ACTOR = 11L;
    private static final Instant NOW = Instant.parse("2026-12-20T12:00:00Z");

    private DataShareService dataShare;
    private OrgFeatureConsentRepository consents;
    private JpaConsentGate gate;

    @BeforeEach
    void setUp() {
        dataShare = mock(DataShareService.class);
        consents = mock(OrgFeatureConsentRepository.class);
        when(dataShare.isOrgsOwnAccount(ORG, BENEFICIARY)).thenReturn(false);
        when(dataShare.scopeOf(ORG, BENEFICIARY)).thenReturn(ShareScope.NONE);
        when(consents.findByOrgIdAndMemberIdAndFeatureKeyAndRevokedAtIsNull(ORG, BENEFICIARY, ConsentKinds.AI_TAILORING)).thenReturn(List.of());
        gate = new JpaConsentGate(dataShare, consents, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void actForStillRequiresTheLiveFullPairing() {
        when(dataShare.scopeOf(ORG, BENEFICIARY)).thenReturn(ShareScope.FULL);
        when(dataShare.viewOf(ORG, BENEFICIARY)).thenReturn(java.util.Optional.of(
            new DataShareService.ShareView(ShareScope.FULL, ACTOR, "org-share/v1", NOW, NOW)
        ));

        assertThat(gate.allows(ORG, BENEFICIARY, ACTOR, ConsentKinds.ACT_FOR)).isTrue();
        assertThat(gate.allows(ORG, BENEFICIARY, 99L, ConsentKinds.ACT_FOR)).isFalse();
    }

    @Test
    void featureConsentAcceptsAConsentedActorOrAnAnyAssigneeRow() {
        OrgFeatureConsent actorRow = consent(ACTOR, null);
        when(consents.findByOrgIdAndMemberIdAndFeatureKeyAndRevokedAtIsNull(ORG, BENEFICIARY, ConsentKinds.AI_TAILORING)).thenReturn(List.of(actorRow));
        assertThat(gate.allows(ORG, BENEFICIARY, ACTOR, ConsentKinds.AI_TAILORING)).isTrue();

        OrgFeatureConsent anyAssignee = consent(null, null);
        when(consents.findByOrgIdAndMemberIdAndFeatureKeyAndRevokedAtIsNull(ORG, BENEFICIARY, ConsentKinds.AI_TAILORING)).thenReturn(List.of(anyAssignee));
        assertThat(gate.allows(ORG, BENEFICIARY, 99L, ConsentKinds.AI_TAILORING)).isTrue();
    }

    @Test
    void revokedOrFutureConsentDoesNotPass() {
        OrgFeatureConsent revoked = consent(ACTOR, NOW.minusSeconds(3600));
        when(consents.findByOrgIdAndMemberIdAndFeatureKeyAndRevokedAtIsNull(ORG, BENEFICIARY, ConsentKinds.AI_TAILORING)).thenReturn(List.of(revoked));
        assertThat(gate.allows(ORG, BENEFICIARY, ACTOR, ConsentKinds.AI_TAILORING)).isFalse();

        OrgFeatureConsent future = new OrgFeatureConsent();
        future.setGrantedAt(NOW.plusSeconds(1));
        future.setGrantedToMemberId(ACTOR);
        when(consents.findByOrgIdAndMemberIdAndFeatureKeyAndRevokedAtIsNull(ORG, BENEFICIARY, ConsentKinds.AI_TAILORING)).thenReturn(List.of(future));
        assertThat(gate.allows(ORG, BENEFICIARY, ACTOR, ConsentKinds.AI_TAILORING)).isFalse();
    }

    @Test
    void organizationOwnedSeatsRemainAvailableWithoutConsultantConsent() {
        when(dataShare.isOrgsOwnAccount(ORG, BENEFICIARY)).thenReturn(true);
        assertThat(gate.allows(ORG, BENEFICIARY, ACTOR, ConsentKinds.AI_TAILORING)).isTrue();
    }

    private static OrgFeatureConsent consent(Long grantedTo, Instant revokedAt) {
        OrgFeatureConsent row = new OrgFeatureConsent();
        row.setOrgId(ORG);
        row.setMemberId(BENEFICIARY);
        row.setFeatureKey(ConsentKinds.AI_TAILORING);
        row.setGrantedToMemberId(grantedTo);
        row.setConsentVersion("consent/v1");
        row.setGrantedAt(NOW.minusSeconds(3600));
        row.setRevokedAt(revokedAt);
        return row;
    }
}
