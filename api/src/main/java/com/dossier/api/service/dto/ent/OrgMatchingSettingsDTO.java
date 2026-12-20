package com.dossier.api.service.dto.ent;

/** The Organization Settings page's nightly AI matching switch and the licensed-consultant coverage behind it. */
public record OrgMatchingSettingsDTO(boolean platformEnabled, boolean enabled, Licensed licensed) {
    public record Licensed(int consultants, int total, String featureName) {}
}
