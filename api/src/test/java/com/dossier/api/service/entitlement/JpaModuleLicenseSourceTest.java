package com.dossier.api.service.entitlement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.dossier.api.domain.ent.billing.OrgModuleLicense;
import com.dossier.api.repository.ent.billing.OrgModuleLicenseRepository;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class JpaModuleLicenseSourceTest {

    private static final long ORG = 17L;
    private static final String MODULE = FeatureKeys.MODULE_TALENT_MARKETING;
    private static final Instant NOW = Instant.parse("2026-12-20T12:00:00Z");

    private OrgModuleLicenseRepository licenses;
    private JpaModuleLicenseSource source;

    @BeforeEach
    void setUp() {
        licenses = mock(OrgModuleLicenseRepository.class);
        source = new JpaModuleLicenseSource(licenses);
    }

    @Test
    void returnsTrueWhenRepositoryFindsLivePositiveQuantityForTheOrganizationAndModule() {
        when(licenses.findLiveByOrgIdAndModuleKey(
            ORG,
            MODULE,
            List.of("ACTIVE", "CANCEL_AT_PERIOD_END"),
            NOW
        )).thenReturn(List.of(new OrgModuleLicense()));

        assertThat(source.hasLiveLicense(ORG, MODULE, NOW)).isTrue();

        verify(licenses).findLiveByOrgIdAndModuleKey(
            eq(ORG),
            eq(MODULE),
            eq(List.of("ACTIVE", "CANCEL_AT_PERIOD_END")),
            eq(NOW)
        );
    }

    @Test
    void returnsFalseWhenNoLiveModuleLicenseExists() {
        when(licenses.findLiveByOrgIdAndModuleKey(
            ORG,
            MODULE,
            List.of("ACTIVE", "CANCEL_AT_PERIOD_END"),
            NOW
        )).thenReturn(List.of());

        assertThat(source.hasLiveLicense(ORG, MODULE, NOW)).isFalse();
    }

    @Test
    void rejectsIncompleteRequestsWithoutReadingTheRepository() {
        assertThat(source.hasLiveLicense(null, MODULE, NOW)).isFalse();
        assertThat(source.hasLiveLicense(ORG, "", NOW)).isFalse();
        assertThat(source.hasLiveLicense(ORG, MODULE, null)).isFalse();

        verifyNoInteractions(licenses);
    }
}
