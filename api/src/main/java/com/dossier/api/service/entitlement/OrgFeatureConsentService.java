package com.dossier.api.service.entitlement;

import com.dossier.api.domain.enumeration.OrgMemberStatus;
import com.dossier.api.domain.enumeration.OrgPermission;
import com.dossier.api.domain.ent.OrgSetting;
import com.dossier.api.domain.org.ConsentEvent;
import com.dossier.api.domain.org.ConsentRequest;
import com.dossier.api.domain.org.OrgFeatureConsent;
import com.dossier.api.repository.ent.OrgSettingRepository;
import com.dossier.api.repository.org.ConsentEventRepository;
import com.dossier.api.repository.org.ConsentRequestRepository;
import com.dossier.api.repository.org.OrgFeatureConsentRepository;
import com.dossier.api.repository.org.OrgMemberRepository;
import com.dossier.api.service.org.OrgAuditService;
import com.dossier.api.service.org.OrgException;
import com.dossier.api.service.org.OrgMembership;
import com.dossier.api.service.org.OrgNotFoundException;
import com.dossier.api.service.settings.EnterpriseSettingKeys;
import com.dossier.api.service.settings.SettingsService;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** X7.6 per-feature consent, including the consultant-owned switch and cooldown-limited requests. */
@Service
@Transactional
public class OrgFeatureConsentService {

    public static final String CURRENT_VERSION = "consent/v1";
    public static final String CONSENT_CHANGED = "CONSENT_CHANGED";
    public static final String TARGET_MEMBER = "MEMBER";
    public static final String GRANTED = "GRANTED";
    public static final String REVOKED = "REVOKED";

    private static final Set<String> FEATURE_CONSENTS = Set.of(
        ConsentKinds.RESUME_EDIT,
        ConsentKinds.RESUME_VIEW_ORG,
        ConsentKinds.AI_TAILORING,
        ConsentKinds.AI_OPTIMIZATION,
        ConsentKinds.MARKETING_ASSIST
    );

    public record ConsentView(
        Long id,
        String featureKey,
        Long grantedToMemberId,
        String consentVersion,
        Instant grantedAt,
        Instant revokedAt
    ) {}

    /** {@code granted=false} revokes the named grant; with no grantee it revokes every live grant for the feature. */
    public record UpdateRequest(String featureKey, Long grantedToMemberId, String consentVersion, Boolean granted) {}

    public record ConsentChange(ConsentView consent, boolean changed) {}

    public record RequestReceipt(
        Long id,
        Long orgId,
        Long memberId,
        String featureKey,
        Long requestedByMemberId,
        Instant createdAt,
        Instant cooldownUntil
    ) {}

    private final OrgFeatureConsentRepository consents;
    private final ConsentRequestRepository requests;
    private final ConsentEventRepository events;
    private final OrgMemberRepository members;
    private final OrgSettingRepository orgSettings;
    private final OrgAuditService audit;
    private final SettingsService settings;
    private Clock clock = Clock.systemUTC();

    @Autowired
    public OrgFeatureConsentService(
        OrgFeatureConsentRepository consents,
        ConsentRequestRepository requests,
        ConsentEventRepository events,
        OrgMemberRepository members,
        OrgSettingRepository orgSettings,
        OrgAuditService audit,
        SettingsService settings
    ) {
        this(consents, requests, events, members, orgSettings, audit, settings, Clock.systemUTC());
    }

    OrgFeatureConsentService(
        OrgFeatureConsentRepository consents,
        ConsentRequestRepository requests,
        ConsentEventRepository events,
        OrgMemberRepository members,
        OrgSettingRepository orgSettings,
        OrgAuditService audit,
        SettingsService settings,
        Clock clock
    ) {
        this.consents = consents;
        this.requests = requests;
        this.events = events;
        this.members = members;
        this.orgSettings = orgSettings;
        this.audit = audit;
        this.settings = settings;
        this.clock = clock;
    }

    void setClock(Clock clock) {
        this.clock = clock;
    }

    private Instant now() {
        return Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    @Transactional(readOnly = true)
    public List<ConsentView> list(OrgMembership me) {
        requireOwner(me);
        Instant now = now();
        return consents.findByOrgIdAndMemberIdAndRevokedAtIsNull(me.orgId(), me.memberId()).stream()
            .filter(row -> row.isLiveAt(now))
            .map(OrgFeatureConsentService::view)
            .toList();
    }

    public ConsentChange update(OrgMembership me, UpdateRequest request) {
        requireOwner(me);
        String featureKey = feature(request == null ? null : request.featureKey());
        Long grantedTo = request == null ? null : request.grantedToMemberId();
        boolean grant = request == null || request.granted() == null || request.granted();
        Instant now = now();
        if (grant) {
            validateGrantee(me.orgId(), me.memberId(), grantedTo);
            String version = version(request == null ? null : request.consentVersion());
            OrgFeatureConsent row = consents.findByOrgIdAndMemberIdAndFeatureKeyAndRevokedAtIsNull(me.orgId(), me.memberId(), featureKey).stream()
                .filter(x -> Objects.equals(x.getGrantedToMemberId(), grantedTo))
                .findFirst()
                .orElseGet(OrgFeatureConsent::new);
            boolean changed = row.getId() == null || !row.isLiveAt(now) || !Objects.equals(version, row.getConsentVersion());
            if (!changed) return new ConsentChange(view(row), false);
            row.setOrgId(me.orgId());
            row.setMemberId(me.memberId());
            row.setFeatureKey(featureKey);
            row.setGrantedToMemberId(grantedTo);
            row.setConsentVersion(version);
            row.setGrantedAt(now);
            row.setRevokedAt(null);
            row.setLiveKey(liveKey(me.orgId(), me.memberId(), featureKey, grantedTo));
            row = consents.save(row);
            record(me.orgId(), me.login(), me.login(), row, GRANTED, me);
            return new ConsentChange(view(row), true);
        }

        List<OrgFeatureConsent> live = consents.findByOrgIdAndMemberIdAndFeatureKeyAndRevokedAtIsNull(me.orgId(), me.memberId(), featureKey).stream()
            .filter(x -> grantedTo == null || Objects.equals(x.getGrantedToMemberId(), grantedTo))
            .filter(x -> x.isLiveAt(now))
            .toList();
        ConsentView last = null;
        for (OrgFeatureConsent row : live) {
            row.setRevokedAt(now);
            row.setLiveKey(null);
            consents.save(row);
            record(me.orgId(), me.login(), me.login(), row, REVOKED, me);
            last = view(row);
        }
        return new ConsentChange(last, !live.isEmpty());
    }

    /** Called by the offboarding chain: the person's grants and grants naming them end immediately. */
    public void endFor(Long orgId, Long memberId, String memberLogin, String actorLogin) {
        Instant now = now();
        Set<Long> ids = new LinkedHashSet<>();
        for (OrgFeatureConsent row : consents.findByOrgIdAndMemberIdAndRevokedAtIsNull(orgId, memberId)) ids.add(row.getId());
        for (OrgFeatureConsent row : consents.findByOrgIdAndGrantedToMemberIdAndRevokedAtIsNull(orgId, memberId)) ids.add(row.getId());
        if (ids.isEmpty()) return;
        for (Long id : ids) {
            OrgFeatureConsent row = findLiveById(orgId, id).orElse(null);
            if (row == null || !row.isLiveAt(now)) continue;
            row.setRevokedAt(now);
            row.setLiveKey(null);
            consents.save(row);
            record(orgId, memberLogin, actorLogin, row, REVOKED, null);
        }
    }

    public RequestReceipt request(OrgMembership me, Long memberId, String featureKey) {
        if (me == null || !me.can(OrgPermission.MEMBER_ACT_FOR)) throw new OrgNotFoundException();
        String kind = feature(featureKey);
        if (memberId == null || memberId.equals(me.memberId())) throw OrgException.invalid("memberId", "must name another active consultant");
        members.findByOrgIdAndId(me.orgId(), memberId).filter(x -> x.getStatus() == OrgMemberStatus.ACTIVE).orElseThrow(OrgNotFoundException::new);
        Instant now = now();
        Optional<ConsentRequest> previous = requests.findFirstByOrgIdAndMemberIdAndFeatureKeyOrderByCreatedAtDesc(me.orgId(), memberId, kind);
        int days = cooldownDays(me.orgId());
        Instant cooldownUntil = previous.map(ConsentRequest::getCreatedAt).map(x -> x.plus(days, ChronoUnit.DAYS)).orElse(null);
        if (cooldownUntil != null && cooldownUntil.isAfter(now)) {
            throw OrgException.coded(429, "CONSENT_COOLDOWN", "Ask again after the consent cooldown expires", java.util.Map.of(
                "featureKey", kind,
                "cooldownUntil", cooldownUntil
            ));
        }
        ConsentRequest row = new ConsentRequest();
        row.setOrgId(me.orgId());
        row.setMemberId(memberId);
        row.setFeatureKey(kind);
        row.setRequestedByMemberId(me.memberId());
        row.setCreatedAt(now);
        row = requests.save(row);
        return new RequestReceipt(row.getId(), row.getOrgId(), row.getMemberId(), row.getFeatureKey(), row.getRequestedByMemberId(), row.getCreatedAt(), now.plus(days, ChronoUnit.DAYS));
    }

    private Optional<OrgFeatureConsent> findLiveById(Long orgId, Long id) {
        return consents.findByOrgIdAndId(orgId, id).filter(x -> x.getRevokedAt() == null);
    }

    private int cooldownDays(Long orgId) {
        int global = Math.max(1, settings.getInt(EnterpriseSettingKeys.ORG_CONSENT_REQUEST_COOLDOWN_DAYS));
        return orgSettings.findByOrgIdAndSettingKey(orgId, EnterpriseSettingKeys.ORG_CONSENT_REQUEST_COOLDOWN_DAYS)
            .map(OrgSetting::getValueJson)
            .map(raw -> validCooldown(raw, global))
            .orElse(global);
    }

    private static int validCooldown(String raw, int fallback) {
        try {
            int value = Integer.parseInt(raw == null ? "" : raw.strip());
            return value >= 1 && value <= 90 ? value : fallback;
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private void requireOwner(OrgMembership me) {
        if (me == null || !me.can(OrgPermission.SELF_SHARE_SCOPE_SET)) throw new OrgNotFoundException();
    }

    private void validateGrantee(Long orgId, Long ownerId, Long grantedTo) {
        if (grantedTo == null) return;
        if (grantedTo.equals(ownerId)) throw OrgException.invalid("grantedToMemberId", "must name another active member");
        members.findByOrgIdAndId(orgId, grantedTo).filter(x -> x.getStatus() == OrgMemberStatus.ACTIVE).orElseThrow(() -> OrgException.invalid("grantedToMemberId", "must name an active member in this organization"));
    }

    private String feature(String raw) {
        String value = raw == null ? "" : raw.trim();
        if (!FEATURE_CONSENTS.contains(value)) throw OrgException.invalid("featureKey", "must be a supported consent kind");
        return value;
    }

    private String version(String raw) {
        String value = raw == null || raw.isBlank() ? CURRENT_VERSION : raw.trim();
        if (value.length() > 20 || value.isBlank()) throw OrgException.invalid("consentVersion", "must be a non-empty consent text version");
        return value;
    }

    private void record(Long orgId, String memberLogin, String actorLogin, OrgFeatureConsent row, String action, OrgMembership actor) {
        ConsentEvent event = new ConsentEvent();
        event.setOrgId(orgId);
        event.setMemberLogin(memberLogin == null ? "member:" + row.getMemberId() : memberLogin);
        event.setActorLogin(actorLogin);
        event.setFeatureKey(row.getFeatureKey());
        event.setGrantedToMemberId(row.getGrantedToMemberId());
        event.setAction(action);
        event.setConsentVersion(row.getConsentVersion());
        event.setCreatedAt(now());
        events.save(event);
        String details = "feature=" + row.getFeatureKey() + ";action=" + action + ";grantedTo=" + row.getGrantedToMemberId();
        if (actor != null) audit.record(actor, CONSENT_CHANGED, TARGET_MEMBER, event.getMemberLogin(), String.valueOf(row.getMemberId()), details);
        else audit.record(orgId, actorLogin == null ? OrgAuditService.SYSTEM_ACTOR : actorLogin, null, CONSENT_CHANGED, TARGET_MEMBER, event.getMemberLogin(), String.valueOf(row.getMemberId()), details, null);
    }

    private static String liveKey(Long orgId, Long memberId, String featureKey, Long grantedTo) {
        return orgId + ":" + memberId + ":" + featureKey + ":" + (grantedTo == null ? 0 : grantedTo);
    }

    private static ConsentView view(OrgFeatureConsent row) {
        return new ConsentView(row.getId(), row.getFeatureKey(), row.getGrantedToMemberId(), row.getConsentVersion(), row.getGrantedAt(), row.getRevokedAt());
    }
}
