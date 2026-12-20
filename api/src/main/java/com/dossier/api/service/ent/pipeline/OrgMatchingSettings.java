package com.dossier.api.service.ent.pipeline;

import com.dossier.api.domain.ent.OrgSetting;
import com.dossier.api.repository.ent.OrgSettingRepository;
import com.dossier.api.service.ResumeBuilderSettings;
import com.dossier.api.service.settings.EnterpriseSettingKeys;
import java.util.Locale;
import org.springframework.stereotype.Service;

/**
 * The two gates for scheduled organization matching. The platform value is the master switch; an organization must
 * also opt in on its own settings page. A missing or malformed organization row is OFF.
 */
@Service
public class OrgMatchingSettings {

    private final OrgSettingRepository orgSettings;
    private final ResumeBuilderSettings settings;

    public OrgMatchingSettings(OrgSettingRepository orgSettings, ResumeBuilderSettings settings) {
        this.orgSettings = orgSettings;
        this.settings = settings;
    }

    /** The platform-admin master switch; an unreadable value fails closed. */
    public boolean platformEnabled() {
        try {
            return settings.getBool(EnterpriseSettingKeys.MATCHING_ENABLED);
        } catch (RuntimeException unreadable) {
            return false;
        }
    }

    /** Whether this organization has opted in; absent or anything other than true is OFF. */
    public boolean orgEnabled(Long orgId) {
        if (orgId == null) return false;
        return orgSettings
            .findByOrgIdAndSettingKey(orgId, EnterpriseSettingKeys.MATCHING_ENABLED)
            .map(OrgSetting::getValueJson)
            .map(value -> "true".equals(value == null ? "" : value.strip().toLowerCase(Locale.ROOT)))
            .orElse(false);
    }

    public boolean enabledFor(Long orgId) {
        return orgId != null && platformEnabled() && orgEnabled(orgId);
    }
}
