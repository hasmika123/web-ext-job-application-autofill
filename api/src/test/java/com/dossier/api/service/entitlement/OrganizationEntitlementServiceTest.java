package com.dossier.api.service.entitlement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.dossier.api.domain.ent.billing.ConsultantLicense;
import com.dossier.api.domain.ent.billing.FeatureDefinition;
import com.dossier.api.domain.ent.billing.LicenseFeature;
import com.dossier.api.domain.ent.billing.OrgBillingAccount;
import com.dossier.api.domain.ent.talent.ConsultantProfile;
import com.dossier.api.repository.catalog.FeatureDefinitionRepository;
import com.dossier.api.repository.ent.billing.ConsultantLicenseRepository;
import com.dossier.api.repository.ent.billing.LicenseChangeRepository;
import com.dossier.api.repository.ent.billing.LicenseFeatureRepository;
import com.dossier.api.repository.ent.billing.OrgBillingAccountRepository;
import com.dossier.api.repository.ent.billing.OrgSubscriptionRepository;
import com.dossier.api.repository.ent.talent.ConsultantProfileRepository;
import com.dossier.api.service.ent.authz.AuthzDecision;
import com.dossier.api.service.ent.authz.AuthzReason;
import com.dossier.api.service.ent.authz.AuthorizationService;
import com.dossier.api.service.ent.authz.Beneficiary;
import com.dossier.api.service.ent.authz.AuthzOperation;
import com.dossier.api.service.org.OrgMembership;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class OrganizationEntitlementServiceTest {

    private static final long ORG = 7L;
    private static final long ACTOR = 11L;
    private static final long BENEFICIARY = 42L;
    private static final long PROFILE = 100L;
    private static final String FEATURE = FeatureKeys.AI_RESUME_TAILORING;
    private static final Instant NOW = Instant.parse("2026-12-20T12:00:00Z");

    private AuthorizationService authorization;
    private ModuleGate modules;
    private com.dossier.api.service.ent.licenses.OrgLicenseGate licenseGate;
    private ConsultantProfileRepository profiles;
    private ConsultantLicenseRepository licenses;
    private LicenseFeatureRepository licenseFeatures;
    private FeatureDefinitionRepository definitions;
    private OrgBillingAccountRepository accounts;
    private OrgSubscriptionRepository subscriptions;
    private LicenseChangeRepository licenseChanges;
    private ConsentGate consent;
    private OrgUsageLedger usage;
    private JdbcTemplate jdbc;
    private OrganizationEntitlementService service;
    private OrgMembership actor;
    private AuthzDecision preAssignment;

    @BeforeEach
    void setUp() {
        authorization = mock(AuthorizationService.class);
        modules = mock(ModuleGate.class);
        licenseGate = mock(com.dossier.api.service.ent.licenses.OrgLicenseGate.class);
        profiles = mock(ConsultantProfileRepository.class);
        licenses = mock(ConsultantLicenseRepository.class);
        licenseFeatures = mock(LicenseFeatureRepository.class);
        definitions = mock(FeatureDefinitionRepository.class);
        accounts = mock(OrgBillingAccountRepository.class);
        subscriptions = mock(OrgSubscriptionRepository.class);
        licenseChanges = mock(LicenseChangeRepository.class);
        consent = mock(ConsentGate.class);
        usage = mock(OrgUsageLedger.class);
        jdbc = mock(JdbcTemplate.class);
        actor = mock(OrgMembership.class);

        when(actor.memberId()).thenReturn(ACTOR);
        when(actor.login()).thenReturn("sarah@example.test");
        preAssignment = AuthzDecision.allow(ORG, actor, BENEFICIARY, List.of("resumes.edit_for"), Map.of());
        when(authorization.authorizeBeforeAssignment(any())).thenReturn(preAssignment);
        when(authorization.authorizeAssignment(any(), eq(preAssignment))).thenReturn(preAssignment);
        when(modules.isOn(anyLong(), anyString(), any())).thenReturn(true);
        when(licenseGate.paused(anyLong(), any())).thenReturn(false);
        when(licenseChanges.findByOrgIdAndStatus(ORG, "PENDING")).thenReturn(List.of());
        when(accounts.findFirstByOrgId(ORG)).thenReturn(Optional.empty());
        when(subscriptions.findFirstByOrgIdOrderByIdDesc(ORG)).thenReturn(Optional.empty());
        doReturn(List.of()).when(jdbc).queryForList(anyString(), eq(String.class), any());
        when(consent.allows(anyLong(), anyLong(), anyLong(), anyString())).thenReturn(true);

        ConsultantProfile profile = new ConsultantProfile();
        profile.setId(PROFILE);
        profile.setOrgId(ORG);
        profile.setMemberId(BENEFICIARY);
        profile.setDisplayName("Anika");
        profile.setEmail("anika@example.test");
        when(profiles.findByOrgIdAndMemberId(ORG, BENEFICIARY)).thenReturn(Optional.of(profile));

        ConsultantLicense license = new ConsultantLicense();
        license.setId(501L);
        license.setOrgId(ORG);
        license.setMemberId(BENEFICIARY);
        license.setConsultantId(PROFILE);
        license.setStatus("ACTIVE");
        license.setStartsAt(NOW.minusSeconds(3600));
        when(licenses.findByOrgIdAndMemberIdOrderByStartsAtDesc(ORG, BENEFICIARY)).thenReturn(List.of(license));

        LicenseFeature feature = new LicenseFeature();
        feature.setOrgId(ORG);
        feature.setLicenseId(501L);
        feature.setFeatureKey(FEATURE);
        feature.setQuantity(1);
        feature.setLive(true);
        feature.setStartsAt(NOW.minusSeconds(3600));
        when(licenseFeatures.findByOrgIdAndLicenseIdOrderByIdAsc(ORG, 501L)).thenReturn(List.of(feature));

        FeatureDefinition definition = new FeatureDefinition();
        definition.setFeatureKey(FEATURE);
        definition.setDefaultAllowance(40L);
        definition.setAllowancePeriod("MONTH");
        definition.setUsageUnit("tailorings");
        when(definitions.findByFeatureKey(FEATURE)).thenReturn(Optional.of(definition));

        service = new OrganizationEntitlementService(
            authorization,
            modules,
            licenseGate,
            profiles,
            licenses,
            licenseFeatures,
            definitions,
            accounts,
            subscriptions,
            licenseChanges,
            consent,
            usage,
            jdbc,
            Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void reservesLicensedFeatureAndReturnsRemainingAllowance() {
        when(usage.reserve(any())).thenReturn(new OrgUsageLedger.Reservation(900L, OrgUsageLedger.Status.RESERVED, 2, 2, 40, "M:2026-12"));

        EntitlementDecision decision = service.check(request(2));

        assertThat(decision.allowed()).isTrue();
        assertThat(decision.reservationId()).isEqualTo(900L);
        assertThat(decision.allowance()).isEqualTo(40L);
        assertThat(decision.remaining()).isEqualTo(38L);
        verify(authorization).authorizeBeforeAssignment(any());
        verify(authorization).authorizeAssignment(any(), eq(preAssignment));
    }

    @Test
    void releasesReservationWhenAssignmentRefuses() {
        when(usage.reserve(any())).thenReturn(new OrgUsageLedger.Reservation(901L, OrgUsageLedger.Status.RESERVED, 1, 1, 40, "M:2026-12"));
        when(authorization.authorizeAssignment(any(), eq(preAssignment)))
            .thenReturn(AuthzDecision.deny(ORG, AuthzReason.NOT_ASSIGNED, List.of("resumes.edit_for")));

        EntitlementDecision decision = service.check(request(1));

        assertThat(decision.allowed()).isFalse();
        assertThat(decision.reasonCode()).isEqualTo(ReasonCode.NOT_ASSIGNED);
        verify(usage).release(eq(ORG), eq(901L), eq("DENIED"), eq(NOW));
    }

    @Test
    void releasesReservationWhenConsentRefuses() {
        when(usage.reserve(any())).thenReturn(new OrgUsageLedger.Reservation(902L, OrgUsageLedger.Status.RESERVED, 1, 1, 40, "M:2026-12"));
        when(jdbc.queryForList(anyString(), eq(String.class), any())).thenReturn(List.of(ConsentKinds.AI_TAILORING));
        when(consent.allows(ORG, BENEFICIARY, ACTOR, ConsentKinds.AI_TAILORING)).thenReturn(false);

        EntitlementDecision decision = service.check(request(1));

        assertThat(decision.allowed()).isFalse();
        assertThat(decision.reasonCode()).isEqualTo(ReasonCode.CONSENT_REQUIRED);
        assertThat(decision.details()).containsEntry("consentKind", ConsentKinds.AI_TAILORING);
        verify(usage).release(eq(ORG), eq(902L), eq("DENIED"), eq(NOW));
    }

    @Test
    void pastDueAfterPaidThroughRefusesAndReleasesReservation() {
        when(usage.reserve(any())).thenReturn(new OrgUsageLedger.Reservation(903L, OrgUsageLedger.Status.RESERVED, 1, 1, 40, "M:2026-12"));
        OrgBillingAccount account = new OrgBillingAccount();
        account.setStatus("PAST_DUE");
        account.setPaidThroughOn(NOW.minusSeconds(86400).atZone(ZoneOffset.UTC).toLocalDate());
        when(accounts.findFirstByOrgId(ORG)).thenReturn(Optional.of(account));

        EntitlementDecision decision = service.check(request(1));

        assertThat(decision.allowed()).isFalse();
        assertThat(decision.reasonCode()).isEqualTo(ReasonCode.SUBSCRIPTION_STATE);
        assertThat(decision.details()).containsEntry("state", "PAST_DUE_LAPSED");
        verify(usage).release(eq(ORG), eq(903L), eq("DENIED"), eq(NOW));
    }

    @Test
    void moduleRefusalStopsBeforeLicenseAndUsage() {
        when(modules.isOn(ORG, FeatureKeys.MODULE_TALENT_MARKETING, NOW)).thenReturn(false);

        EntitlementDecision decision = service.check(
            new EntitlementRequest(
                new EntitlementContext.Org(ORG, ACTOR, BENEFICIARY),
                FeatureKeys.MARKETING_ASSISTED_APPLICATIONS,
                1,
                "module-attempt",
                "submission",
                8L,
                "submissions.prepare",
                AuthzOperation.WRITE
            )
        );

        assertThat(decision.allowed()).isFalse();
        assertThat(decision.reasonCode()).isEqualTo(ReasonCode.MODULE_OFF);
        verifyNoInteractions(profiles, usage);
    }

    @Test
    void personalContextNeverReadsOrganizationSources() {
        EntitlementDecision decision = service.check(
            new EntitlementRequest(new EntitlementContext.Personal(1L, "person@example.test"), FEATURE, 0, null, null, null, null)
        );

        assertThat(decision.allowed()).isFalse();
        assertThat(decision.reasonCode()).isEqualTo(ReasonCode.PRO_REQUIRED);
        verifyNoInteractions(authorization, modules, profiles, licenses, licenseFeatures, definitions, usage);
    }

    private EntitlementRequest request(long quantity) {
        return new EntitlementRequest(
            new EntitlementContext.Org(ORG, ACTOR, BENEFICIARY),
            FEATURE,
            quantity,
            quantity == 0 ? null : "tailor:" + quantity,
            "resume",
            77L,
            "resumes.edit_for",
            AuthzOperation.WRITE
        );
    }
}
