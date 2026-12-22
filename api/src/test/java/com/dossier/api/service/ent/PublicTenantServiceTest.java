package com.dossier.api.service.ent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.dossier.api.domain.org.Organization;
import com.dossier.api.repository.ent.OrgBrandingRepository;
import com.dossier.api.repository.org.OrganizationRepository;
import com.dossier.api.service.GoogleIdTokenService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class PublicTenantServiceTest {

    @Test
    void exposesGoogleOnlyWhenTheSharedVerifierIsConfigured() {
        OrganizationRepository organizations = mock(OrganizationRepository.class);
        OrgBrandingRepository brandings = mock(OrgBrandingRepository.class);
        GoogleIdTokenService google = mock(GoogleIdTokenService.class);
        TenantGoogleSignInPolicy policy = mock(TenantGoogleSignInPolicy.class);
        Organization org = new Organization();
        org.setId(7L);
        org.setName("Acme");
        when(organizations.findByOrgId(7L)).thenReturn(Optional.of(org));

        PublicTenantService service = new PublicTenantService(organizations, brandings, new ObjectMapper(), null, null, google, policy);

        when(policy.enabled(org.mockito.ArgumentMatchers.any())).thenReturn(true);
        assertThat(service.forContext(TenantContext.tenant(7L, null, "acme.example")).orElseThrow().login().google()).isTrue();

        when(policy.enabled(org.mockito.ArgumentMatchers.any())).thenReturn(false);
        assertThat(service.forContext(TenantContext.tenant(7L, null, "acme.example")).orElseThrow().login().google()).isFalse();
    }
}
