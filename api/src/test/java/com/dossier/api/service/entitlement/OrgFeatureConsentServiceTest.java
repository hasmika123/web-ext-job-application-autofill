package com.dossier.api.service.entitlement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dossier.api.domain.enumeration.OrgMemberStatus;
import com.dossier.api.domain.enumeration.OrgRole;
import com.dossier.api.domain.enumeration.OrgStatus;
import com.dossier.api.domain.org.ConsentRequest;
import com.dossier.api.domain.org.OrgFeatureConsent;
import com.dossier.api.domain.org.OrgMember;
import com.dossier.api.repository.ent.OrgSettingRepository;
import com.dossier.api.repository.org.ConsentEventRepository;
import com.dossier.api.repository.org.ConsentRequestRepository;
import com.dossier.api.repository.org.OrgFeatureConsentRepository;
import com.dossier.api.repository.org.OrgMemberRepository;
import com.dossier.api.service.org.OrgAuditService;
import com.dossier.api.service.org.OrgException;
import com.dossier.api.service.org.OrgMembership;
import com.dossier.api.service.settings.SettingsService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class OrgFeatureConsentServiceTest {

    private static final long ORG = 7L;
    private static final long CONSULTANT = 42L;
    private static final long MARKETER = 11L;
    private static final Instant NOW = Instant.parse("2026-12-20T12:00:00Z");

    private OrgFeatureConsentRepository consents;
    private ConsentRequestRepository requests;
    private ConsentEventRepository events;
    private OrgMemberRepository members;
    private SettingsService settings;
    private OrgFeatureConsentService service;

    @BeforeEach
    void setUp() {
        consents = mock(OrgFeatureConsentRepository.class);
        requests = mock(ConsentRequestRepository.class);
        events = mock(ConsentEventRepository.class);
        members = mock(OrgMemberRepository.class);
        OrgSettingRepository orgSettings = mock(OrgSettingRepository.class);
        OrgAuditService audit = mock(OrgAuditService.class);
        settings = mock(SettingsService.class);
        when(settings.getInt(com.dossier.api.service.settings.EnterpriseSettingKeys.ORG_CONSENT_REQUEST_COOLDOWN_DAYS)).thenReturn(7);
        when(members.findByOrgIdAndId(ORG, CONSULTANT)).thenReturn(Optional.of(activeMember(CONSULTANT)));
        when(members.findByOrgIdAndId(ORG, MARKETER)).thenReturn(Optional.of(activeMember(MARKETER)));
        when(consents.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(requests.save(any())).thenAnswer(inv -> {
            ConsentRequest row = inv.getArgument(0);
            row.setId(91L);
            return row;
        });
        service = new OrgFeatureConsentService(consents, requests, events, members, orgSettings, audit, settings, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void grantsAndRevokesAreImmediateAndAuditedAsEvents() {
        when(consents.findByOrgIdAndMemberIdAndFeatureKeyAndRevokedAtIsNull(ORG, CONSULTANT, ConsentKinds.AI_TAILORING)).thenReturn(List.of());
        OrgFeatureConsentService.ConsentChange granted = service.update(
            consultant(), new OrgFeatureConsentService.UpdateRequest(ConsentKinds.AI_TAILORING, MARKETER, "consent/v1", true)
        );

        assertThat(granted.changed()).isTrue();
        assertThat(granted.consent().grantedToMemberId()).isEqualTo(MARKETER);
        verify(events).save(any());
        verify(consents).save(any());

        OrgFeatureConsent row = new OrgFeatureConsent();
        row.setId(12L);
        row.setOrgId(ORG);
        row.setMemberId(CONSULTANT);
        row.setFeatureKey(ConsentKinds.AI_TAILORING);
        row.setGrantedToMemberId(MARKETER);
        row.setConsentVersion("consent/v1");
        row.setGrantedAt(NOW.minusSeconds(30));
        when(consents.findByOrgIdAndMemberIdAndFeatureKeyAndRevokedAtIsNull(ORG, CONSULTANT, ConsentKinds.AI_TAILORING)).thenReturn(List.of(row));

        OrgFeatureConsentService.ConsentChange revoked = service.update(
            consultant(), new OrgFeatureConsentService.UpdateRequest(ConsentKinds.AI_TAILORING, MARKETER, null, false)
        );

        assertThat(revoked.changed()).isTrue();
        assertThat(row.getRevokedAt()).isEqualTo(NOW);
        assertThat(row.getLiveKey()).isNull();
    }

    @Test
    void aSecondRequestInsideTheConfiguredCooldownIsRejected() {
        OrgMember member = activeMember(CONSULTANT);
        when(members.findByOrgIdAndId(ORG, CONSULTANT)).thenReturn(Optional.of(member));
        when(requests.findFirstByOrgIdAndMemberIdAndFeatureKeyOrderByCreatedAtDesc(ORG, CONSULTANT, ConsentKinds.AI_TAILORING)).thenReturn(Optional.empty());
        OrgFeatureConsentService.RequestReceipt first = service.request(marketer(), CONSULTANT, ConsentKinds.AI_TAILORING);
        assertThat(first.cooldownUntil()).isEqualTo(NOW.plusSeconds(7 * 24 * 60 * 60L));

        ConsentRequest prior = new ConsentRequest();
        prior.setCreatedAt(NOW.minusSeconds(60));
        when(requests.findFirstByOrgIdAndMemberIdAndFeatureKeyOrderByCreatedAtDesc(ORG, CONSULTANT, ConsentKinds.AI_TAILORING)).thenReturn(Optional.of(prior));
        assertThatThrownBy(() -> service.request(marketer(), CONSULTANT, ConsentKinds.AI_TAILORING))
            .isInstanceOf(OrgException.class)
            .satisfies(error -> assertThat(((OrgException) error).getCode()).isEqualTo("CONSENT_COOLDOWN"));
    }

    @Test
    void offboardingEndsConsentOwnedByTheSeatAndConsentNamingTheSeat() {
        OrgFeatureConsent owned = consent(31L, CONSULTANT, null);
        OrgFeatureConsent named = consent(32L, 99L, CONSULTANT);
        when(consents.findByOrgIdAndMemberIdAndRevokedAtIsNull(ORG, CONSULTANT)).thenReturn(List.of(owned));
        when(consents.findByOrgIdAndGrantedToMemberIdAndRevokedAtIsNull(ORG, CONSULTANT)).thenReturn(List.of(named));
        when(consents.findByOrgIdAndId(ORG, 31L)).thenReturn(Optional.of(owned));
        when(consents.findByOrgIdAndId(ORG, 32L)).thenReturn(Optional.of(named));

        service.endFor(ORG, CONSULTANT, "consultant-login", "owner-login");

        assertThat(owned.getRevokedAt()).isEqualTo(NOW);
        assertThat(named.getRevokedAt()).isEqualTo(NOW);
        verify(events, org.mockito.Mockito.times(2)).save(any());
    }

    private static OrgMembership consultant() {
        return new OrgMembership(ORG, CONSULTANT, 100L, "consultant-login", OrgRole.OWNER, OrgMemberStatus.ACTIVE, OrgStatus.ACTIVE);
    }

    private static OrgMembership marketer() {
        return new OrgMembership(ORG, MARKETER, 101L, "marketer-login", OrgRole.MARKETER, OrgMemberStatus.ACTIVE, OrgStatus.ACTIVE);
    }

    private static OrgMember activeMember(Long id) {
        OrgMember row = new OrgMember();
        row.setId(id);
        row.setOrgId(ORG);
        row.setStatus(OrgMemberStatus.ACTIVE);
        return row;
    }

    private static OrgFeatureConsent consent(Long id, Long memberId, Long grantedTo) {
        OrgFeatureConsent row = new OrgFeatureConsent();
        row.setId(id);
        row.setOrgId(ORG);
        row.setMemberId(memberId);
        row.setFeatureKey(ConsentKinds.AI_TAILORING);
        row.setGrantedToMemberId(grantedTo);
        row.setConsentVersion("consent/v1");
        row.setGrantedAt(NOW.minusSeconds(60));
        return row;
    }
}
