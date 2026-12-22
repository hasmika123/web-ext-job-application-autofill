package com.dossier.api.service.ent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.dossier.api.domain.ent.OrgHostname;
import com.dossier.api.domain.ent.OrgSetting;
import com.dossier.api.repository.ent.OrgHostnameRepository;
import com.dossier.api.repository.ent.OrgSettingRepository;
import com.dossier.api.service.GoogleIdTokenService;
import com.dossier.api.service.settings.EnterpriseSettingKeys;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class TenantGoogleSignInPolicyTest {

    private final GoogleIdTokenService google = mock(GoogleIdTokenService.class);
    private final OrgHostnameRepository hostnames = mock(OrgHostnameRepository.class);
    private final OrgSettingRepository settings = mock(OrgSettingRepository.class);
    private final TenantGoogleSignInPolicy policy = new TenantGoogleSignInPolicy(google, hostnames, settings);
    private final TenantContext context = TenantContext.tenant(7L, 11L, "careers.acme.test");
    private final OrgHostname current = new OrgHostname();
    private final OrgHostname primary = new OrgHostname();

    @BeforeEach
    void setup() {
        current.setGoogleOriginRegistered(false);
        primary.setGoogleOriginRegistered(false);
        when(google.isConfigured()).thenReturn(true);
        when(hostnames.findByOrgIdAndId(7L, 11L)).thenReturn(Optional.of(current));
        when(hostnames.findPrimaryByOrgId(7L)).thenReturn(Optional.of(primary));
        OrgSetting enabled = new OrgSetting();
        enabled.setValueJson("true");
        when(settings.findByOrgIdAndSettingKey(7L, EnterpriseSettingKeys.ORG_SECURITY_GOOGLE_SIGNIN)).thenReturn(Optional.of(enabled));
    }

    @Test
    void requiresBothOrganizationOptInAndRegisteredOrigin() {
        assertThat(policy.enabled(context)).isFalse();

        current.setGoogleOriginRegistered(true);
        assertThat(policy.enabled(context)).isTrue();

        when(settings.findByOrgIdAndSettingKey(7L, EnterpriseSettingKeys.ORG_SECURITY_GOOGLE_SIGNIN)).thenReturn(Optional.empty());
        assertThat(policy.enabled(context)).isFalse();
    }

    @Test
    void acceptsTheRegisteredPrimaryWhenTheCurrentHostIsNotRegistered() {
        primary.setGoogleOriginRegistered(true);
        assertThat(policy.enabled(context)).isTrue();
    }

    @Test
    void staysOffWhenTheSharedGoogleClientIsNotConfigured() {
        current.setGoogleOriginRegistered(true);
        when(google.isConfigured()).thenReturn(false);
        assertThat(policy.enabled(context)).isFalse();
    }
}
