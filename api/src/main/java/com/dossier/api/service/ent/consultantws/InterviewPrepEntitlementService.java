package com.dossier.api.service.ent.consultantws;

import com.dossier.api.domain.ent.billing.ConsultantLicense;
import com.dossier.api.domain.ent.billing.FeatureDefinition;
import com.dossier.api.domain.ent.billing.LicenseFeature;
import com.dossier.api.domain.ent.talent.ConsultantProfile;
import com.dossier.api.repository.catalog.FeatureDefinitionRepository;
import com.dossier.api.repository.ent.billing.LicenseFeatureRepository;
import com.dossier.api.service.ent.billing.MatchingUsageLedger;
import com.dossier.api.service.ent.licenses.OrgLicenseGate;
import com.dossier.api.service.entitlement.FeatureKeys;
import com.dossier.api.service.ai.AiCallContext;
import com.dossier.api.service.org.OrgException;
import com.dossier.api.service.org.OrgMembership;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Organization license and usage reservation for the consultant-owned PREP call. */
@Service
public class InterviewPrepEntitlementService {

    public static final String FEATURE = FeatureKeys.INTERVIEW_AI_PREP;
    public static final String UNIT = "sessions";
    public static final String REFERENCE_TYPE = "interview_prep";

    public record Decision(MatchingUsageLedger.Reservation reservation, AiCallContext aiContext) {}

    private final OrgLicenseGate licenses;
    private final FeatureDefinitionRepository definitions;
    private final LicenseFeatureRepository licenseFeatures;
    private final MatchingUsageLedger usage;

    public InterviewPrepEntitlementService(
        OrgLicenseGate licenses,
        FeatureDefinitionRepository definitions,
        LicenseFeatureRepository licenseFeatures,
        MatchingUsageLedger usage
    ) {
        this.licenses = licenses;
        this.definitions = definitions;
        this.licenseFeatures = licenseFeatures;
        this.usage = usage;
    }

    @Transactional
    public Decision reserve(OrgMembership me, ConsultantProfile consultant, String attemptId, Instant now) {
        if (me == null || consultant == null || me.orgId() == null || me.memberId() == null || me.login() == null || attemptId == null || attemptId.isBlank()) {
            throw OrgException.coded(404, "NOT_FOUND", "Interview prep is not available.", Map.of());
        }
        if (!licenses.has(me.orgId(), consultant.getId(), FEATURE, now)) {
            throw OrgException.coded(402, "FEATURE_NOT_LICENSED", "Your organization licence does not include AI interview preparation.", Map.of("featureKey", FEATURE));
        }

        FeatureDefinition definition = definitions.findByFeatureKey(FEATURE).orElse(null);
        long allowance = allowance(me.orgId(), consultant.getId(), definition, now);
        if (allowance < 1) {
            throw OrgException.coded(402, "FEATURE_ALLOWANCE_EXHAUSTED", "Your AI interview-prep allowance is used up for this period.", Map.of("featureKey", FEATURE));
        }

        YearMonth month = YearMonth.from(now.atZone(ZoneOffset.UTC));
        Instant start = month.atDay(1).atStartOfDay().toInstant(ZoneOffset.UTC);
        Instant end = month.plusMonths(1).atDay(1).atStartOfDay().toInstant(ZoneOffset.UTC);
        String key = me.orgId() + ":" + FEATURE + ":" + REFERENCE_TYPE + ":" + me.memberId() + ":" + attemptId.strip();
        MatchingUsageLedger.Reservation reservation = usage.reserve(new MatchingUsageLedger.Request(
            me.orgId(), me.memberId(), consultant.getId(), me.memberId(), me.login(), me.login(), FEATURE,
            definition == null || definition.getUsageUnit() == null ? UNIT : definition.getUsageUnit(), 1, allowance,
            "M:" + month, start, end, key, REFERENCE_TYPE, consultant.getId(), now,
            definition == null || definition.getReserveTtlSeconds() == null ? 900 : Math.max(1, definition.getReserveTtlSeconds())
        ));
        if (!reservation.allowed()) {
            throw OrgException.coded(402, "FEATURE_ALLOWANCE_EXHAUSTED", "Your AI interview-prep allowance is used up for this period.", Map.of("featureKey", FEATURE));
        }
        return new Decision(reservation, AiCallContext.organization(me.login(), me.login(), me.orgId(), FEATURE, reservation.id()));
    }

    public void commit(OrgMembership me, Decision decision, Instant now) {
        if (decision != null && decision.reservation() != null && decision.reservation().id() != null) usage.commit(me.orgId(), decision.reservation().id(), 1, now);
    }

    public void release(OrgMembership me, Decision decision, String reason, Instant now) {
        if (decision != null && decision.reservation() != null && decision.reservation().id() != null) usage.release(me.orgId(), decision.reservation().id(), reason, now);
    }

    private long allowance(Long orgId, Long consultantId, FeatureDefinition definition, Instant now) {
        if (definition == null || definition.getDefaultAllowance() == null) return 0;
        Optional<ConsultantLicense> license = licenses.liveLicense(orgId, consultantId, now);
        if (license.isEmpty()) return 0;
        for (LicenseFeature row : licenseFeatures.findByOrgIdAndLicenseIdOrderByIdAsc(orgId, license.get().getId())) {
            if (!FEATURE.equals(row.getFeatureKey()) || !Boolean.TRUE.equals(row.getLive())) continue;
            if (row.getStartsAt() != null && row.getStartsAt().isAfter(now)) continue;
            if (row.getEndsAt() != null && !row.getEndsAt().isAfter(now)) continue;
            if (row.getAllowanceOverride() != null) return Math.max(0, row.getAllowanceOverride());
            long quantity = row.getQuantity() == null ? 1 : Math.max(1, row.getQuantity());
            return Math.max(0, definition.getDefaultAllowance()) * quantity;
        }
        return 0;
    }
}
