package com.dossier.api.service.ent;

import com.dossier.api.domain.ent.OrgHostname;
import com.dossier.api.domain.ent.OrgSetting;
import com.dossier.api.repository.ent.OrgHostnameRepository;
import com.dossier.api.repository.ent.OrgSettingRepository;
import com.dossier.api.service.GoogleIdTokenService;
import com.dossier.api.service.settings.EnterpriseSettingKeys;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The single tenant-side decision for Google sign-in (enterprise-v2 X3.7 / E14).
 * Google is available only when the deployment has a client id, the organization
 * opted in, and either the request host or the organization's primary host was
 * explicitly registered by a platform admin.
 */
@Service
public class TenantGoogleSignInPolicy {

    private final GoogleIdTokenService google;
    private final OrgHostnameRepository hostnames;
    private final OrgSettingRepository settings;

    public TenantGoogleSignInPolicy(GoogleIdTokenService google, OrgHostnameRepository hostnames, OrgSettingRepository settings) {
        this.google = google;
        this.hostnames = hostnames;
        this.settings = settings;
    }

    @Transactional(readOnly = true)
    public boolean enabled(TenantContext context) {
        if (context == null || !context.isTenant() || context.orgId() == null || !google.isConfigured()) return false;
        if (!orgOptedIn(context.orgId())) return false;
        return originRegistered(context);
    }

    @Transactional(readOnly = true)
    public boolean originRegistered(TenantContext context) {
        if (context == null || !context.isTenant() || context.orgId() == null) return false;
        if (context.hostnameId() != null && hostnames.findByOrgIdAndId(context.orgId(), context.hostnameId()).map(OrgHostname::isGoogleOriginRegistered).orElse(false)) {
            return true;
        }
        return hostnames.findPrimaryByOrgId(context.orgId()).map(OrgHostname::isGoogleOriginRegistered).orElse(false);
    }

    private boolean orgOptedIn(Long orgId) {
        return settings.findByOrgIdAndSettingKey(orgId, EnterpriseSettingKeys.ORG_SECURITY_GOOGLE_SIGNIN)
            .map(OrgSetting::getValueJson)
            .map(this::isTrue)
            .orElse(false);
    }

    private boolean isTrue(String value) {
        return value != null && "true".equals(value.strip().toLowerCase(java.util.Locale.ROOT));
    }
}
