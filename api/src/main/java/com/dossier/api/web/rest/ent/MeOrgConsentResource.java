package com.dossier.api.web.rest.ent;

import com.dossier.api.domain.enumeration.OrgPermission;
import com.dossier.api.domain.enumeration.ShareScope;
import com.dossier.api.service.DemoGuard;
import com.dossier.api.service.entitlement.OrgFeatureConsentService;
import com.dossier.api.service.org.DataShareService;
import com.dossier.api.service.org.OrgAuditService;
import com.dossier.api.service.org.OrgMembership;
import com.dossier.api.web.filter.RateLimitFilter;
import com.dossier.api.web.rest.org.OrgPermissionRequired;
import com.dossier.api.service.ent.authz.Beneficiary;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Consultant-owned sharing and per-feature act-for consent contracts (X7.6). */
@RestController("entMeOrgConsentResource")
@RequestMapping
@Tag(name = "Organization consent")
public class MeOrgConsentResource {

    public record ShareRequest(ShareScope scope, Long fullToMemberId, String consentVersion) {}

    public record ConsentRequestBody(String featureKey) {}

    private final DataShareService dataShare;
    private final OrgFeatureConsentService consents;
    private final DemoGuard demoGuard;

    public MeOrgConsentResource(DataShareService dataShare, OrgFeatureConsentService consents, DemoGuard demoGuard) {
        this.dataShare = dataShare;
        this.consents = consents;
        this.demoGuard = demoGuard;
    }

    @Operation(summary = "Feature consents", description = "The signed-in consultant's live per-feature act-for consents. OWN only; a missing grant is not a consent."
    )
    @GetMapping("/api/me/orgs/{orgId}/feature-consents")
    @OrgPermissionRequired(OrgPermission.SELF_SHARE_SCOPE_SET)
    public List<OrgFeatureConsentService.ConsentView> featureConsents(@RequestAttribute(OrgPermissionRequired.MEMBERSHIP_ATTRIBUTE) OrgMembership me) {
        return consents.list(me);
    }

    @Operation(summary = "Grant or revoke a feature consent", description = "Body {featureKey, grantedToMemberId?, consentVersion?, granted?}. Null grantedToMemberId means any valid assignee. Revoke is immediate and audited."
    )
    @PutMapping("/api/me/orgs/{orgId}/feature-consents")
    @OrgPermissionRequired(OrgPermission.SELF_SHARE_SCOPE_SET)
    public OrgFeatureConsentService.ConsentChange updateFeatureConsent(
        @RequestAttribute(OrgPermissionRequired.MEMBERSHIP_ATTRIBUTE) OrgMembership me,
        @RequestBody OrgFeatureConsentService.UpdateRequest body
    ) {
        demoGuard.assertNotDemo();
        return consents.update(me, body);
    }

    @Operation(summary = "Set organization sharing", description = "The existing DataShareService grant contract exposed over HTTP: {scope, fullToMemberId, consentVersion}."
    )
    @PutMapping("/api/me/orgs/{orgId}/share")
    @OrgPermissionRequired(OrgPermission.SELF_SHARE_SCOPE_SET)
    public DataShareService.ShareView share(
        @RequestAttribute(OrgPermissionRequired.MEMBERSHIP_ATTRIBUTE) OrgMembership me,
        @RequestBody ShareRequest body,
        HttpServletRequest request
    ) {
        demoGuard.assertNotDemo();
        String ua = request.getHeader(HttpHeaders.USER_AGENT);
        DataShareService.ShareContext context = new DataShareService.ShareContext(
            OrgAuditService.hashIp(RateLimitFilter.clientIp(request)),
            OrgAuditService.hashIp(ua)
        );
        return dataShare.grant(me, body == null ? null : body.scope(), body == null ? null : body.fullToMemberId(), body == null ? null : body.consentVersion(), context);
    }

    @Operation(summary = "Request a consultant's consent", description = "Any act-for caller may ask once per configured cooldown for one consent kind. The request is tenant-scoped and creates one consent_request row."
    )
    @PostMapping("/api/orgs/{orgId}/consultants/{memberId}/consent-requests")
    @OrgPermissionRequired(value = OrgPermission.MEMBER_ACT_FOR, beneficiary = Beneficiary.PATH_MEMBER)
    public ResponseEntity<OrgFeatureConsentService.RequestReceipt> requestConsent(
        @RequestAttribute(OrgPermissionRequired.MEMBERSHIP_ATTRIBUTE) OrgMembership me,
        @PathVariable Long memberId,
        @RequestBody ConsentRequestBody body
    ) {
        demoGuard.assertNotDemo();
        return ResponseEntity.status(HttpStatus.CREATED).body(consents.request(me, memberId, body == null ? null : body.featureKey()));
    }
}
