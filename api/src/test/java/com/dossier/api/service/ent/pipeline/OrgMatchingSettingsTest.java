package com.dossier.api.service.ent.pipeline;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.dossier.api.domain.ent.OrgSetting;
import com.dossier.api.repository.ent.OrgSettingRepository;
import com.dossier.api.service.ResumeBuilderSettings;
import com.dossier.api.service.settings.EnterpriseSettingKeys;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class OrgMatchingSettingsTest {

    @Mock OrgSettingRepository orgSettings;
    @Mock ResumeBuilderSettings platform;

    @Test
    void requiresBothThePlatformMasterAndTheOrganizationOptIn() {
        when(platform.getBool(EnterpriseSettingKeys.MATCHING_ENABLED)).thenReturn(true);
        when(orgSettings.findByOrgIdAndSettingKey(7L, EnterpriseSettingKeys.MATCHING_ENABLED)).thenReturn(Optional.of(row("true")));

        OrgMatchingSettings settings = new OrgMatchingSettings(orgSettings, platform);

        assertThat(settings.platformEnabled()).isTrue();
        assertThat(settings.orgEnabled(7L)).isTrue();
        assertThat(settings.enabledFor(7L)).isTrue();
    }

    @Test
    void missingMalformedOrFalseOrganizationValuesAreOffAndPlatformReadFailuresFailClosed() {
        when(platform.getBool(EnterpriseSettingKeys.MATCHING_ENABLED)).thenThrow(new IllegalStateException("unreadable"));
        when(orgSettings.findByOrgIdAndSettingKey(7L, EnterpriseSettingKeys.MATCHING_ENABLED)).thenReturn(Optional.of(row("yes")));

        OrgMatchingSettings settings = new OrgMatchingSettings(orgSettings, platform);

        assertThat(settings.platformEnabled()).isFalse();
        assertThat(settings.orgEnabled(7L)).isFalse();
        assertThat(settings.orgEnabled(null)).isFalse();
        assertThat(settings.enabledFor(7L)).isFalse();
    }

    private static OrgSetting row(String value) {
        OrgSetting row = new OrgSetting();
        row.setValueJson(value);
        return row;
    }
}
