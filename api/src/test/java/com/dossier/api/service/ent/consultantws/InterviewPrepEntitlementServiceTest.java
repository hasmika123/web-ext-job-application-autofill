package com.dossier.api.service.ent.consultantws;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dossier.api.domain.ent.billing.ConsultantLicense;
import com.dossier.api.domain.ent.billing.FeatureDefinition;
import com.dossier.api.domain.ent.billing.LicenseFeature;
import com.dossier.api.domain.ent.talent.ConsultantProfile;
import com.dossier.api.domain.enumeration.OrgMemberStatus;
import com.dossier.api.domain.enumeration.OrgStatus;
import com.dossier.api.repository.catalog.FeatureDefinitionRepository;
import com.dossier.api.repository.ent.billing.LicenseFeatureRepository;
import com.dossier.api.service.ai.AiCallContext;
import com.dossier.api.service.ent.billing.MatchingUsageLedger;
import com.dossier.api.service.ent.licenses.OrgLicenseGate;
import com.dossier.api.service.org.OrgMembership;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class InterviewPrepEntitlementServiceTest {

    private static final Long ORG = 7L;
    private static final Long MEMBER = 10L;
    private static final Long CONSULTANT = 41L;
    private static final Instant NOW = Instant.parse("2026-12-19T10:00:00Z");

    private final OrgLicenseGate licenses = org.mockito.Mockito.mock(OrgLicenseGate.class);
    private final FeatureDefinitionRepository definitions = org.mockito.Mockito.mock(FeatureDefinitionRepository.class);
    private final LicenseFeatureRepository licenseFeatures = org.mockito.Mockito.mock(LicenseFeatureRepository.class);
    private final MatchingUsageLedger usage = org.mockito.Mockito.mock(MatchingUsageLedger.class);
    private final InterviewPrepEntitlementService service = new InterviewPrepEntitlementService(licenses, definitions, licenseFeatures, usage);
    private final OrgMembership membership = new OrgMembership(ORG, MEMBER, 100L, "consultant@example.org", null, OrgMemberStatus.ACTIVE, OrgStatus.ACTIVE, List.of(), Map.of());
    private final ConsultantProfile consultant = new ConsultantProfile();

    @BeforeEach
    void setUp() {
        consultant.setId(CONSULTANT);
        consultant.setOrgId(ORG);
        when(licenses.has(ORG, CONSULTANT, InterviewPrepEntitlementService.FEATURE, NOW)).thenReturn(true);

        FeatureDefinition definition = new FeatureDefinition();
        definition.setFeatureKey(InterviewPrepEntitlementService.FEATURE);
        definition.setUsageUnit(InterviewPrepEntitlementService.UNIT);
        definition.setDefaultAllowance(20L);
        definition.setReserveTtlSeconds(900);
        when(definitions.findByFeatureKey(InterviewPrepEntitlementService.FEATURE)).thenReturn(Optional.of(definition));

        ConsultantLicense license = new ConsultantLicense();
        license.setId(61L);
        when(licenses.liveLicense(ORG, CONSULTANT, NOW)).thenReturn(Optional.of(license));
        LicenseFeature feature = new LicenseFeature();
        feature.setLicenseId(61L);
        feature.setFeatureKey(InterviewPrepEntitlementService.FEATURE);
        feature.setLive(true);
        feature.setQuantity(1);
        when(licenseFeatures.findByOrgIdAndLicenseIdOrderByIdAsc(ORG, 61L)).thenReturn(List.of(feature));
        when(usage.reserve(any())).thenReturn(new MatchingUsageLedger.Reservation(99L, MatchingUsageLedger.ReserveStatus.RESERVED, 1, "RESERVED"));
    }

    @Test
    void reserveUsesTheOrganizationLicenseAndProducesOrganizationAiContext() {
        InterviewPrepEntitlementService.Decision decision = service.reserve(membership, consultant, "attempt-1", NOW);

        AiCallContext context = decision.aiContext();
        assertThat(decision.reservation().allowed()).isTrue();
        assertThat(context.actorLogin()).isEqualTo("consultant@example.org");
        assertThat(context.beneficiaryLogin()).isEqualTo("consultant@example.org");
        assertThat(context.orgId()).isEqualTo(ORG);
        assertThat(context.featureKey()).isEqualTo(InterviewPrepEntitlementService.FEATURE);
        assertThat(context.usageEventId()).isEqualTo(99L);

        ArgumentCaptor<MatchingUsageLedger.Request> request = ArgumentCaptor.forClass(MatchingUsageLedger.Request.class);
        verify(usage).reserve(request.capture());
        assertThat(request.getValue().allowance()).isEqualTo(20L);
        assertThat(request.getValue().unit()).isEqualTo("sessions");
        assertThat(request.getValue().idempotencyKey()).isEqualTo("7:interview.ai_prep:interview_prep:10:attempt-1");
    }

    @Test
    void anUnlicensedConsultantCannotReserveUsage() {
        when(licenses.has(ORG, CONSULTANT, InterviewPrepEntitlementService.FEATURE, NOW)).thenReturn(false);

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.reserve(membership, consultant, "attempt-1", NOW))
            .isInstanceOf(com.dossier.api.service.org.OrgException.class)
            .hasMessageContaining("licence");
        verify(usage, never()).reserve(any());
    }

    @Test
    void commitAndReleaseDelegateToTheUsageLedger() {
        InterviewPrepEntitlementService.Decision decision = service.reserve(membership, consultant, "attempt-1", NOW);

        service.commit(membership, decision, NOW.plusSeconds(2));
        service.release(membership, decision, "provider_failed", NOW.plusSeconds(3));

        verify(usage).commit(eq(ORG), eq(99L), eq(1L), eq(NOW.plusSeconds(2)));
        verify(usage).release(eq(ORG), eq(99L), eq("provider_failed"), eq(NOW.plusSeconds(3)));
    }
}
