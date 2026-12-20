package com.dossier.api.service.ent.mkt;

import com.dossier.api.domain.ent.OrgSetting;
import com.dossier.api.repository.ent.OrgSettingRepository;
import com.dossier.api.service.ResumeBuilderSettings;
import com.dossier.api.service.ent.mkt.MarketerAccess.Area;
import com.dossier.api.service.settings.EnterpriseSettingKeys;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Collection;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/** Resolves the O6 default area set using the normal platform registry plus an organization override. */
@Service
public class MarketerVisibilitySettings {

    public record Definition(Area area, String key, String label, boolean standardDefault) {}

    private static final List<Definition> AREAS = List.of(
        new Definition(Area.PROFILE, "PROFILE_CONTACT", "Profile and contact", true),
        new Definition(Area.RESUMES, "RESUMES", "Resumes", true),
        new Definition(Area.APPLICATIONS, "APPLICATIONS", "Applications", true),
        new Definition(Area.INTERVIEWS, "INTERVIEWS", "Interviews", true),
        new Definition(Area.SUBMISSIONS, "SUBMISSIONS", "Submissions", true),
        new Definition(Area.PLACEMENT, "PLACEMENT_CLIENT", "Placement and client", false),
        new Definition(Area.TIMESHEETS, "TIMESHEETS", "Timesheets", false),
        new Definition(Area.DOCUMENTS, "DOCUMENTS", "Documents", false)
    );
    private static final Map<String, Definition> BY_KEY = AREAS.stream().collect(java.util.stream.Collectors.toUnmodifiableMap(Definition::key, d -> d));
    private static final Set<String> STANDARD = AREAS.stream().filter(Definition::standardDefault).map(Definition::key).collect(java.util.stream.Collectors.toUnmodifiableSet());

    private final OrgSettingRepository orgSettings;
    private final ResumeBuilderSettings settings;
    private final ObjectMapper mapper;

    public MarketerVisibilitySettings(OrgSettingRepository orgSettings, ResumeBuilderSettings settings, ObjectMapper mapper) {
        this.orgSettings = orgSettings;
        this.settings = settings;
        this.mapper = mapper;
    }

    public List<Definition> areas() {
        return AREAS;
    }

    public Definition definition(String key) {
        return BY_KEY.get(key);
    }

    public Set<String> defaultKeys(Long orgId) {
        Set<String> platform = parse(Arrays.asList(settings.getJson(EnterpriseSettingKeys.ORG_MARKETER_VISIBILITY_DEFAULT_AREAS, String[].class)));
        if (orgId == null) return platform;
        return orgSettings.findByOrgIdAndSettingKey(orgId, EnterpriseSettingKeys.ORG_MARKETER_VISIBILITY_DEFAULT_AREAS)
            .map(OrgSetting::getValueJson)
            .map(this::parseJson)
            .filter(s -> !s.isEmpty())
            .orElse(platform);
    }

    public Set<String> standardKeys() {
        return STANDARD;
    }

    public Set<String> parse(Collection<String> keys) {
        Set<String> out = new LinkedHashSet<>();
        if (keys != null) for (String key : keys) if (BY_KEY.containsKey(key)) out.add(key);
        // A marketer must always be able to identify the consultant and the assignment itself.
        out.add("PROFILE_CONTACT");
        return Set.copyOf(out);
    }

    private Set<String> parseJson(String raw) {
        try {
            JsonNode node = mapper.readTree(raw);
            if (!EnterpriseSettingKeys.marketerVisibilityAreas(node)) return Set.of();
            return parse(Arrays.asList(mapper.treeToValue(node, String[].class)));
        } catch (Exception e) {
            return Set.of();
        }
    }
}
