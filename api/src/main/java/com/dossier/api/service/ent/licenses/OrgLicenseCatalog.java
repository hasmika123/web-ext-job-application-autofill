package com.dossier.api.service.ent.licenses;

import com.dossier.api.service.catalog.PresetService;
import com.dossier.api.service.catalog.dto.CatalogRulesDTOs.PresetDTO;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read-only access to the shared feature-catalog rules used by the organization licence flow.
 * Prices remain in {@link OrgLicenseService.Prices}; this class only reads catalog metadata and
 * rules, so the configure page cannot invent allowances or dependency behavior in the browser.
 */
@Service
public class OrgLicenseCatalog {

    public record Dependency(String featureKey, String requiresFeatureKey, String kind, String note) {}

    public record Limit(String key, Long value, String period) {}

    private final JdbcTemplate jdbc;
    private final PresetService presets;

    public OrgLicenseCatalog(JdbcTemplate jdbc, PresetService presets) {
        this.jdbc = jdbc;
        this.presets = presets;
    }

    @Transactional(readOnly = true)
    public List<Dependency> dependenciesFor(String featureKey) {
        return jdbc.query(
            "SELECT feature_key, requires_feature_key, kind, note FROM feature_dependency WHERE feature_key = ? AND active = TRUE ORDER BY kind, requires_feature_key",
            (rs, i) -> new Dependency(rs.getString("feature_key"), rs.getString("requires_feature_key"), rs.getString("kind"), rs.getString("note")),
            featureKey
        );
    }

    @Transactional(readOnly = true)
    public List<Dependency> dependencies() {
        return jdbc.query(
            "SELECT feature_key, requires_feature_key, kind, note FROM feature_dependency WHERE active = TRUE ORDER BY feature_key, kind, requires_feature_key",
            (rs, i) -> new Dependency(rs.getString("feature_key"), rs.getString("requires_feature_key"), rs.getString("kind"), rs.getString("note"))
        );
    }

    @Transactional(readOnly = true)
    public List<Limit> limitsFor(String featureKey) {
        return jdbc.query(
            "SELECT limit_key, limit_value, period FROM feature_definition_limit WHERE feature_key = ? ORDER BY limit_key",
            (rs, i) -> new Limit(rs.getString("limit_key"), rs.getLong("limit_value"), rs.getString("period")),
            featureKey
        );
    }

    @Transactional(readOnly = true)
    public List<PresetDTO> activePresets() {
        return presets.list().stream().filter(p -> Boolean.TRUE.equals(p.active())).toList();
    }
}
