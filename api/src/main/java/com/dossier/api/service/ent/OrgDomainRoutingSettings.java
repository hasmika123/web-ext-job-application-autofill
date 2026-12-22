package com.dossier.api.service.ent;

import com.dossier.api.domain.ent.OrgSetting;
import com.dossier.api.repository.ent.OrgSettingRepository;
import com.dossier.api.service.settings.EnterpriseSettingKeys;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

/** Reads the two organization-owned host-routing choices with the documented safe defaults. */
@Service
public class OrgDomainRoutingSettings {

    private final OrgSettingRepository settings;
    private final ObjectMapper mapper;

    public OrgDomainRoutingSettings(OrgSettingRepository settings, ObjectMapper mapper) {
        this.settings = settings;
        this.mapper = mapper;
    }

    public boolean redirectNonPrimary(Long orgId) {
        JsonNode value = value(orgId, EnterpriseSettingKeys.ORG_DOMAINS_REDIRECT_NON_PRIMARY);
        return value == null || !value.isBoolean() ? true : value.booleanValue();
    }

    public boolean redirectSubdomain(Long orgId) {
        JsonNode value = value(orgId, EnterpriseSettingKeys.ORG_DOMAINS_SUBDOMAIN_MODE);
        return value != null && value.isTextual() && "REDIRECT".equalsIgnoreCase(value.textValue().strip());
    }

    private JsonNode value(Long orgId, String key) {
        if (orgId == null) return null;
        return settings.findByOrgIdAndSettingKey(orgId, key).map(OrgSetting::getValueJson).map(this::parse).orElse(null);
    }

    private JsonNode parse(String raw) {
        try {
            return raw == null ? null : mapper.readTree(raw);
        } catch (Exception e) {
            return null;
        }
    }
}
