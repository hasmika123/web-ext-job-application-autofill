package com.dossier.api.service.entitlement;

import com.dossier.api.domain.ent.billing.ConsultantLicense;
import com.dossier.api.domain.ent.billing.FeatureDefinition;
import com.dossier.api.domain.ent.billing.LicenseChange;
import com.dossier.api.domain.ent.billing.LicenseFeature;
import com.dossier.api.domain.ent.billing.OrgBillingAccount;
import com.dossier.api.domain.ent.billing.OrgSubscription;
import com.dossier.api.domain.ent.talent.ConsultantProfile;
import com.dossier.api.repository.catalog.FeatureDefinitionRepository;
import com.dossier.api.repository.ent.billing.ConsultantLicenseRepository;
import com.dossier.api.repository.ent.billing.LicenseChangeRepository;
import com.dossier.api.repository.ent.billing.LicenseFeatureRepository;
import com.dossier.api.repository.ent.billing.OrgBillingAccountRepository;
import com.dossier.api.repository.ent.billing.OrgSubscriptionRepository;
import com.dossier.api.repository.ent.talent.ConsultantProfileRepository;
import com.dossier.api.service.ent.authz.AuthzDecision;
import com.dossier.api.service.ent.authz.AuthzOperation;
import com.dossier.api.service.ent.authz.AuthzReason;
import com.dossier.api.service.ent.authz.AuthzRequest;
import com.dossier.api.service.ent.authz.AuthorizationService;
import com.dossier.api.service.ent.authz.Beneficiary;
import com.dossier.api.service.ent.licenses.OrgLicenseGate;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The organization entitlement boundary for X5.6. It delegates tenant,
 * membership, organization state, permission and scope work to
 * {@link AuthorizationService}, then evaluates the remaining contracts in the
 * documented order: module, beneficiary license, reservation, assignment,
 * consent and subscription state.
 */
@Service
public class OrganizationEntitlementService {

    private static final Logger LOG = LoggerFactory.getLogger(OrganizationEntitlementService.class);
    private static final long RESERVATION_TTL_SECONDS = 900;
    private static final List<String> GRANTING_LICENSE_STATES = List.of("ACTIVE", "CANCEL_AT_PERIOD_END");

    private final AuthorizationService authorization;
    private final ModuleGate modules;
    private final OrgLicenseGate licenseGate;
    private final ConsultantProfileRepository profiles;
    private final ConsultantLicenseRepository licenses;
    private final LicenseFeatureRepository licenseFeatures;
    private final FeatureDefinitionRepository definitions;
    private final OrgBillingAccountRepository accounts;
    private final OrgSubscriptionRepository subscriptions;
    private final LicenseChangeRepository licenseChanges;
    private final ConsentGate consent;
    private final OrgUsageLedger usage;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    @Autowired
    public OrganizationEntitlementService(
        AuthorizationService authorization,
        ModuleGate modules,
        OrgLicenseGate licenseGate,
        ConsultantProfileRepository profiles,
        ConsultantLicenseRepository licenses,
        LicenseFeatureRepository licenseFeatures,
        FeatureDefinitionRepository definitions,
        OrgBillingAccountRepository accounts,
        OrgSubscriptionRepository subscriptions,
        LicenseChangeRepository licenseChanges,
        ConsentGate consent,
        OrgUsageLedger usage,
        JdbcTemplate jdbc
    ) {
        this(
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
            Clock.systemUTC()
        );
    }

    OrganizationEntitlementService(
        AuthorizationService authorization,
        ModuleGate modules,
        OrgLicenseGate licenseGate,
        ConsultantProfileRepository profiles,
        ConsultantLicenseRepository licenses,
        LicenseFeatureRepository licenseFeatures,
        FeatureDefinitionRepository definitions,
        OrgBillingAccountRepository accounts,
        OrgSubscriptionRepository subscriptions,
        LicenseChangeRepository licenseChanges,
        ConsentGate consent,
        OrgUsageLedger usage,
        JdbcTemplate jdbc,
        Clock clock
    ) {
        this.authorization = authorization;
        this.modules = modules;
        this.licenseGate = licenseGate;
        this.profiles = profiles;
        this.licenses = licenses;
        this.licenseFeatures = licenseFeatures;
        this.definitions = definitions;
        this.accounts = accounts;
        this.subscriptions = subscriptions;
        this.licenseChanges = licenseChanges;
        this.consent = consent;
        this.usage = usage;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** Check without throwing for a business refusal. */
    @Transactional(readOnly = true)
    public EntitlementDecision check(EntitlementRequest request) {
        if (request == null || !(request.context() instanceof EntitlementContext.Org org)) {
            return deny(ReasonCode.PRO_REQUIRED, Map.of("context", "ORG"));
        }
        if (request.featureKey() == null || request.featureKey().isBlank()) {
            Map<String, Object> details = new LinkedHashMap<>();
            if (request.featureKey() != null) details.put("featureKey", request.featureKey());
            return deny(ReasonCode.FEATURE_NOT_LICENSED, details);
        }
        if (request.quantity() < 0) throw new IllegalArgumentException("quantity cannot be negative");
        if (request.quantity() > 0 && (request.idempotencyKey() == null || request.idempotencyKey().isBlank())) {
            return deny(ReasonCode.IDEMPOTENCY_KEY_REQUIRED, Map.of("header", "Idempotency-Key"));
        }

        Instant now = clock.instant();
        AuthzRequest authzRequest = authzRequest(request, org);
        AuthzDecision preAssignment = authorization.authorizeBeforeAssignment(authzRequest);
        if (!preAssignment.allowed()) return denied(preAssignment);
        if (!Objects.equals(preAssignment.actorMemberId(), org.actorMemberId())) {
            return deny(ReasonCode.NOT_MEMBER, Map.of());
        }

        String moduleKey = FeatureModuleRegistry.moduleFor(request.featureKey()).orElse(null);
        if (moduleKey != null && !modules.isOn(org.orgId(), moduleKey, now)) {
            return deny(ReasonCode.MODULE_OFF, Map.of("moduleKey", moduleKey));
        }

        FeatureGrant grant = featureGrant(org.orgId(), org.beneficiaryMemberId(), request.featureKey(), now);
        if (!grant.licensed()) {
            return deny(
                ReasonCode.FEATURE_NOT_LICENSED,
                Map.of("featureKey", request.featureKey(), "licensed", false, "canSelfServe", false)
            );
        }

        OrgUsageLedger.Reservation reservation = null;
        if (request.quantity() > 0) {
            if (grant.profileId() == null || grant.allowance() <= 0) {
                return deny(
                    ReasonCode.FEATURE_ALLOWANCE_EXHAUSTED,
                    allowanceDetails(request.featureKey(), grant, 0)
                );
            }
            reservation = usage.reserve(
                new OrgUsageLedger.Request(
                    org.orgId(),
                    org.beneficiaryMemberId(),
                    grant.profileId(),
                    org.actorMemberId(),
                    preAssignment.membership().login(),
                    null,
                    request.featureKey(),
                    grant.unit(),
                    request.quantity(),
                    grant.allowance(),
                    grant.periodKey(),
                    grant.periodStart(),
                    grant.periodEnd(),
                    request.idempotencyKey().strip(),
                    request.referenceType(),
                    request.referenceId(),
                    now,
                    RESERVATION_TTL_SECONDS
                )
            );
            if (!reservation.allowed()) {
                return deny(
                    ReasonCode.FEATURE_ALLOWANCE_EXHAUSTED,
                    allowanceDetails(request.featureKey(), grant, reservation.used())
                );
            }
        }

        AuthzDecision assigned = authorization.authorizeAssignment(authzRequest, preAssignment);
        if (!assigned.allowed()) {
            release(org.orgId(), reservation, now, "DENIED");
            return denied(assigned);
        }

        for (String consentKind : consentDependencies(request)) {
            if (consent.allows(org.orgId(), org.beneficiaryMemberId(), org.actorMemberId(), consentKind)) continue;
            release(org.orgId(), reservation, now, "DENIED");
            return deny(
                ReasonCode.CONSENT_REQUIRED,
                Map.of(
                    "beneficiary", org.beneficiaryMemberId(),
                    "beneficiaryMemberId", org.beneficiaryMemberId(),
                    "consentKind", consentKind,
                    "requestable", true,
                    "requestUrl", "/api/orgs/" + org.orgId() + "/consultants/" + org.beneficiaryMemberId() + "/consent-requests"
                )
            );
        }

        Optional<String> subscriptionFailure = subscriptionFailure(org.orgId(), grant.licenseId(), now);
        if (subscriptionFailure.isPresent()) {
            release(org.orgId(), reservation, now, "DENIED");
            return deny(ReasonCode.SUBSCRIPTION_STATE, Map.of("state", subscriptionFailure.get()));
        }

        long remaining = reservation == null ? grant.allowance() : Math.max(0, grant.allowance() - reservation.used());
        return EntitlementDecision.allow(grant.allowance(), remaining, grant.periodEnd(), reservation == null ? null : reservation.id());
    }

    /** Check and throw the stable entitlement exception on a refusal. */
    public void require(EntitlementRequest request) {
        requireDecision(request);
    }

    /** Check and return the allowed decision so an HTTP handler can settle its reservation. */
    public EntitlementDecision requireDecision(EntitlementRequest request) {
        EntitlementDecision decision = check(request);
        if (!decision.allowed()) throw new EntitlementException(decision.reasonCode(), decision.details());
        return decision;
    }

    /** A menu-safe access check: it never reserves usage. */
    public boolean has(EntitlementContext context, String featureKey) {
        return check(new EntitlementRequest(context, featureKey, 0, null, null, null, null, AuthzOperation.READ)).allowed();
    }

    private AuthzRequest authzRequest(EntitlementRequest request, EntitlementContext.Org org) {
        boolean self = org.actorMemberId() == org.beneficiaryMemberId();
        return new AuthzRequest(
            org.orgId(),
            request.permissionKey() == null || request.permissionKey().isBlank() ? List.of() : List.of(request.permissionKey()),
            self ? Beneficiary.SELF : Beneficiary.PATH_MEMBER,
            self ? null : org.beneficiaryMemberId(),
            request.operation(),
            false,
            null,
            null,
            request.featureKey(),
            0,
            null
        );
    }

    private FeatureGrant featureGrant(Long orgId, Long memberId, String featureKey, Instant now) {
        ConsultantProfile profile = profiles.findByOrgIdAndMemberId(orgId, memberId).orElse(null);
        if (profile == null) return FeatureGrant.none();

        ConsultantLicense license = licenses.findByOrgIdAndMemberIdOrderByStartsAtDesc(orgId, memberId).stream()
            .filter(l -> GRANTING_LICENSE_STATES.contains(l.getStatus()) && within(l.getStartsAt(), l.getEndsAt(), now))
            .findFirst()
            .orElse(null);
        if (license == null) return FeatureGrant.none();

        FeatureDefinition definition = definitions.findByFeatureKey(featureKey).orElse(null);
        if (definition == null) return FeatureGrant.none();

        if (!FeatureKeys.BASE_CONSULTANT.equals(featureKey)) {
            if (licenseGate.paused(orgId, now)) return FeatureGrant.none();
            LicenseFeature row = licenseFeatures.findByOrgIdAndLicenseIdOrderByIdAsc(orgId, license.getId()).stream()
                .filter(f -> featureKey.equals(f.getFeatureKey()) && Boolean.TRUE.equals(f.getLive()) && within(f.getStartsAt(), f.getEndsAt(), now))
                .findFirst()
                .orElse(null);
            if (row == null) return FeatureGrant.none();
            long quantity = row.getQuantity() == null ? 1 : Math.max(1, row.getQuantity());
            long unitAllowance = row.getAllowanceOverride() == null ? value(definition.getDefaultAllowance()) : row.getAllowanceOverride();
            return grant(profile, license, definition, unitAllowance * quantity, now);
        }
        return grant(profile, license, definition, value(definition.getDefaultAllowance()), now);
    }

    private FeatureGrant grant(ConsultantProfile profile, ConsultantLicense license, FeatureDefinition definition, long allowance, Instant now) {
        Period period = Period.of(definition.getAllowancePeriod(), now);
        return new FeatureGrant(
            true,
            license.getId(),
            profile.getId(),
            allowance,
            definition.getUsageUnit(),
            period.key(),
            period.start(),
            period.end(),
            license.getStatus()
        );
    }

    private Optional<String> subscriptionFailure(Long orgId, Long licenseId, Instant now) {
        if (licenseId != null) {
            for (LicenseChange change : licenseChanges.findByOrgIdAndStatus(orgId, "PENDING")) {
                if (!Objects.equals(change.getLicenseId(), licenseId) || change.getEffectiveAt() == null || change.getEffectiveAt().isAfter(now)) continue;
                if (List.of("SUSPEND", "END", "CANCEL").contains(change.getKind())) return Optional.of("PENDING_" + change.getKind());
            }
        }

        Optional<OrgBillingAccount> account = accounts.findFirstByOrgId(orgId);
        if (account.isPresent()) {
            OrgBillingAccount a = account.get();
            LocalDate paidThrough = a.getPaidThroughOn();
            LocalDate today = LocalDate.ofInstant(now, ZoneOffset.UTC);
            if ("PAST_DUE".equals(a.getStatus()) && paidThrough != null && today.isAfter(paidThrough)) return Optional.of("PAST_DUE_LAPSED");
            if (List.of("SUSPENDED", "CANCELED", "CLOSED").contains(a.getStatus())) return Optional.of(a.getStatus());
        }

        Optional<OrgSubscription> subscription = subscriptions.findFirstByOrgIdOrderByIdDesc(orgId);
        if (subscription.isPresent() && !"LOCAL".equalsIgnoreCase(subscription.get().getSource())) {
            String status = subscription.get().getStatus();
            if (List.of("UNPAID", "CANCELED", "INCOMPLETE", "INCOMPLETE_EXPIRED").contains(status)) return Optional.of(status);
        }
        return Optional.empty();
    }

    private List<String> consentDependencies(EntitlementRequest request) {
        LinkedHashSet<String> dependencies = new LinkedHashSet<>();
        try {
            dependencies.addAll(jdbc.queryForList(
                "SELECT requires_feature_key FROM feature_dependency WHERE feature_key = ? AND kind = 'CONSENT' AND active = TRUE ORDER BY requires_feature_key",
                String.class,
                request.featureKey()
            ));
        } catch (RuntimeException e) {
            LOG.error("Unable to read consent dependencies for {}; refusing closed", request.featureKey(), e);
            dependencies.add("consent.catalog_unavailable");
        }
        if ("resumes.edit_for".equals(request.permissionKey())) dependencies.add(ConsentKinds.RESUME_EDIT);
        if ("resumes.view_org".equals(request.permissionKey())) dependencies.add(ConsentKinds.RESUME_VIEW_ORG);
        return List.copyOf(dependencies);
    }

    private void release(Long orgId, OrgUsageLedger.Reservation reservation, Instant now, String reason) {
        if (reservation != null && reservation.newlyReserved()) usage.release(orgId, reservation.id(), reason, now);
    }

    private static EntitlementDecision denied(AuthzDecision decision) {
        return deny(ReasonCode.from(decision.reason()), decision.details());
    }

    private static EntitlementDecision deny(ReasonCode reason, Map<String, Object> details) {
        return EntitlementDecision.deny(reason, details);
    }

    private static Map<String, Object> allowanceDetails(String featureKey, FeatureGrant grant, long used) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("featureKey", featureKey);
        details.put("allowance", grant.allowance());
        details.put("used", used);
        details.put("resetsAt", grant.periodEnd());
        return details;
    }

    private static boolean within(Instant start, Instant end, Instant now) {
        return (start == null || !start.isAfter(now)) && (end == null || end.isAfter(now));
    }

    private static long value(Long value) {
        return value == null ? 0 : value;
    }

    private record FeatureGrant(
        boolean licensed,
        Long licenseId,
        Long profileId,
        long allowance,
        String unit,
        String periodKey,
        Instant periodStart,
        Instant periodEnd,
        String licenseStatus
    ) {
        static FeatureGrant none() {
            return new FeatureGrant(false, null, null, 0, "units", null, null, null, null);
        }
    }

    private record Period(String key, Instant start, Instant end) {
        static Period of(String allowancePeriod, Instant now) {
            if ("DAY".equalsIgnoreCase(allowancePeriod)) {
                LocalDate day = LocalDate.ofInstant(now, ZoneOffset.UTC);
                return new Period("D:" + day, day.atStartOfDay().toInstant(ZoneOffset.UTC), day.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC));
            }
            YearMonth month = YearMonth.from(now.atZone(ZoneOffset.UTC));
            return new Period(
                "M:" + month,
                month.atDay(1).atStartOfDay().toInstant(ZoneOffset.UTC),
                month.plusMonths(1).atDay(1).atStartOfDay().toInstant(ZoneOffset.UTC)
            );
        }
    }
}
