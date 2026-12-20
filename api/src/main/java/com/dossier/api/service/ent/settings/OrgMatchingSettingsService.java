package com.dossier.api.service.ent.settings;

import com.dossier.api.domain.ent.OrgSetting;
import com.dossier.api.domain.enumeration.OrgStatus;
import com.dossier.api.domain.org.Organization;
import com.dossier.api.repository.ent.OrgSettingRepository;
import com.dossier.api.repository.org.OrganizationRepository;
import com.dossier.api.service.dto.ent.OrgMatchingSettingsDTO;
import com.dossier.api.service.ent.pipeline.OpportunityMatchingEntitlementService;
import com.dossier.api.service.ent.pipeline.OrgMatchingSettings;
import com.dossier.api.service.org.OrgAuditService;
import com.dossier.api.service.org.OrgException;
import com.dossier.api.service.org.OrgMembership;
import com.dossier.api.service.org.OrgNotFoundException;
import com.dossier.api.service.settings.EnterpriseSettingKeys;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Iterator;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Organization Settings for the nightly matching producer. The platform switch is the master gate; the organization
 * switch is OFF by default and is stored in the organization's own setting row. Every change is audited, and the
 * licensed count is limited to active consultants in this organization.
 */
@Service
public class OrgMatchingSettingsService {

    public static final String PLATFORM_OFF = "MATCHING_PLATFORM_OFF";
    public static final String FEATURE_NAME = "AI job matching";

    private final OrganizationRepository organizations;
    private final OrgSettingRepository orgSettings;
    private final OrgMatchingSettings settings;
    private final OpportunityMatchingEntitlementService entitlement;
    private final OrgAuditService audit;

    public OrgMatchingSettingsService(
        OrganizationRepository organizations,
        OrgSettingRepository orgSettings,
        OrgMatchingSettings settings,
        OpportunityMatchingEntitlementService entitlement,
        OrgAuditService audit
    ) {
        this.organizations = organizations;
        this.orgSettings = orgSettings;
        this.settings = settings;
        this.entitlement = entitlement;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public OrgMatchingSettingsDTO get(OrgMembership me) {
        return view(load(me).getId());
    }

    @Transactional
    public OrgMatchingSettingsDTO save(OrgMembership me, JsonNode body) {
        if (body == null || !body.isObject()) throw OrgException.invalid("body", "must be an object");
        for (Iterator<String> it = body.fieldNames(); it.hasNext();) {
            String field = it.next();
            if (!"enabled".equals(field)) throw OrgException.invalid(field, "is not a setting you can change here");
        }
        Organization org = load(me);
        if (!body.has("enabled")) return view(org.getId());
        JsonNode enabled = body.get("enabled");
        if (!enabled.isBoolean()) throw OrgException.invalid("enabled", "must be true or false");
        if (!settings.platformEnabled()) {
            throw OrgException.coded(409, PLATFORM_OFF, "AI job matching is not available on your plan yet. Contact Kiwiply.", Map.of());
        }

        Long orgId = org.getId();
        boolean old = settings.orgEnabled(orgId);
        boolean next = enabled.booleanValue();
        if (old != next) {
            upsert(me, String.valueOf(next));
            audit.record(me, OrgAuditService.ORG_SETTINGS, OrgAuditService.TARGET_ORG, null, orgId.toString(), "section=matching enabled old=" + word(old) + " new=" + word(next));
        }
        return view(orgId);
    }

    private OrgMatchingSettingsDTO view(Long orgId) {
        OpportunityMatchingEntitlementService.Coverage coverage = entitlement.coverage(orgId);
        return new OrgMatchingSettingsDTO(
            settings.platformEnabled(),
            settings.orgEnabled(orgId),
            new OrgMatchingSettingsDTO.Licensed(coverage.licensed(), coverage.consultants(), FEATURE_NAME)
        );
    }

    private Organization load(OrgMembership me) {
        if (me == null) throw new OrgNotFoundException();
        Organization org = organizations.findByOrgId(me.orgId()).orElseThrow(OrgNotFoundException::new);
        if (org.getStatus() == OrgStatus.CLOSED) throw OrgException.coded(409, "ORG_CLOSED", "This organization is closed.", Map.of());
        return org;
    }

    private void upsert(OrgMembership me, String value) {
        OrgSetting row = orgSettings.findByOrgIdAndSettingKey(me.orgId(), EnterpriseSettingKeys.MATCHING_ENABLED).orElseGet(() -> {
            OrgSetting setting = new OrgSetting();
            setting.setOrgId(me.orgId());
            setting.setSettingKey(EnterpriseSettingKeys.MATCHING_ENABLED);
            return setting;
        });
        row.setValueJson(value);
        row.setUpdatedBy(me.login());
        orgSettings.saveAndFlush(row);
    }

    private static String word(boolean enabled) {
        return enabled ? "on" : "off";
    }
}
