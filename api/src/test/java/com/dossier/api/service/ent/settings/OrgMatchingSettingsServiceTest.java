package com.dossier.api.service.ent.settings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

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
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class OrgMatchingSettingsServiceTest {

    @Mock OrganizationRepository organizations;
    @Mock OrgSettingRepository orgSettings;
    @Mock OrgMatchingSettings settings;
    @Mock OpportunityMatchingEntitlementService entitlement;
    @Mock OrgAuditService audit;

    private final ObjectMapper mapper = new ObjectMapper();
    private final Organization organization = organization(7L);
    private final OrgMembership admin = new OrgMembership(7L, 11L, 21L, "admin", null, null, OrgStatus.ACTIVE, List.of(), Map.of());

    @Test
    void readsTheMasterSwitchOptInAndLicensedCoverage() {
        when(organizations.findByOrgId(7L)).thenReturn(Optional.of(organization));
        when(settings.platformEnabled()).thenReturn(true);
        when(settings.orgEnabled(7L)).thenReturn(false);
        when(entitlement.coverage(7L)).thenReturn(new OpportunityMatchingEntitlementService.Coverage(1, 3));

        OrgMatchingSettingsDTO view = service().get(admin);

        assertThat(view.platformEnabled()).isTrue();
        assertThat(view.enabled()).isFalse();
        assertThat(view.licensed()).isEqualTo(new OrgMatchingSettingsDTO.Licensed(1, 3, "AI job matching"));
    }

    @Test
    void savesAndAuditsOnlyAChangedOptIn() throws Exception {
        when(organizations.findByOrgId(7L)).thenReturn(Optional.of(organization));
        when(settings.platformEnabled()).thenReturn(true);
        when(settings.orgEnabled(7L)).thenReturn(false, true);
        when(orgSettings.findByOrgIdAndSettingKey(any(), any())).thenReturn(Optional.empty());
        when(entitlement.coverage(7L)).thenReturn(new OpportunityMatchingEntitlementService.Coverage(0, 0));

        OrgMatchingSettingsDTO view = service().save(admin, mapper.readTree("{\"enabled\":true}"));

        assertThat(view.enabled()).isTrue();
        ArgumentCaptor<OrgSetting> row = ArgumentCaptor.forClass(OrgSetting.class);
        verify(orgSettings).saveAndFlush(row.capture());
        assertThat(row.getValue().getOrgId()).isEqualTo(7L);
        assertThat(row.getValue().getSettingKey()).isEqualTo("enterprise.matching.enabled");
        assertThat(row.getValue().getValueJson()).isEqualTo("true");
        verify(audit).record(admin, OrgAuditService.ORG_SETTINGS, OrgAuditService.TARGET_ORG, null, "7", "section=matching enabled old=off new=on");
    }

    @Test
    void refusesWritesWhenThePlatformMasterIsOff() throws Exception {
        when(organizations.findByOrgId(7L)).thenReturn(Optional.of(organization));
        when(settings.platformEnabled()).thenReturn(false);

        assertThatThrownBy(() -> service().save(admin, mapper.readTree("{\"enabled\":true}")))
            .isInstanceOf(OrgException.class)
            .satisfies(error -> assertThat(((OrgException) error).getCode()).isEqualTo(OrgMatchingSettingsService.PLATFORM_OFF));
        verify(orgSettings, never()).saveAndFlush(any());
        verify(audit, never()).record(any(), any(), any(), any(), any(), any());
    }

    private OrgMatchingSettingsService service() {
        return new OrgMatchingSettingsService(organizations, orgSettings, settings, entitlement, audit);
    }

    private static Organization organization(Long id) {
        Organization org = new Organization();
        org.setId(id);
        org.setStatus(OrgStatus.ACTIVE);
        return org;
    }
}
