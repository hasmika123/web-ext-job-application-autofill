package com.dossier.api.web.rest.ent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.dossier.api.IntegrationTest;
import com.dossier.api.domain.AppSetting;
import com.dossier.api.domain.ent.billing.ConsultantLicense;
import com.dossier.api.domain.ent.billing.LicenseFeature;
import com.dossier.api.domain.ent.billing.Product;
import com.dossier.api.domain.ent.talent.ConsultantProfile;
import com.dossier.api.domain.org.Organization;
import com.dossier.api.repository.catalog.ProductRepository;
import com.dossier.api.repository.ent.billing.ConsultantLicenseRepository;
import com.dossier.api.repository.ent.billing.LicenseFeatureRepository;
import com.dossier.api.repository.ent.talent.ConsultantProfileRepository;
import com.dossier.api.service.ent.pipeline.OpportunityMatchingEntitlementService;
import com.dossier.api.service.ent.pipeline.OrgMatchingSettings;
import com.dossier.api.service.settings.EnterpriseSettingKeys;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.transaction.annotation.Transactional;

/** The Organization Settings contract for 5.1: org opt-in, platform gate, tenant isolation, audit and license coverage. */
@IntegrationTest
@AutoConfigureMockMvc
@Transactional
class OrgMatchingSettingsIT extends MemberItSupport {

    private static final String WRITER = "org-matching-settings-it";

    @Autowired OrgMatchingSettings matchingSettings;
    @Autowired ConsultantProfileRepository consultants;
    @Autowired ConsultantLicenseRepository licenses;
    @Autowired LicenseFeatureRepository licenseFeatures;
    @Autowired ProductRepository products;

    @AfterEach
    void cleanPlatform() {
        for (AppSetting setting : settingRows.findAll()) if (WRITER.equals(setting.getUpdatedBy())) settingRows.delete(setting);
        settingsCache.invalidate();
    }

    private void platform(boolean enabled) {
        settingRows.findById(EnterpriseSettingKeys.MATCHING_ENABLED).ifPresent(settingRows::delete);
        settingRows.flush();
        settingRows.save(new AppSetting(EnterpriseSettingKeys.MATCHING_ENABLED, String.valueOf(enabled), WRITER, Instant.now()));
        settingsCache.invalidate();
    }

    private static String url(Organization organization) {
        return "/api/orgs/" + organization.getId() + "/org-settings/matching";
    }

    @Test
    void isOffForEveryOrganizationUntilItsAdminOptsIn() throws Exception {
        platform(true);

        JsonNode result = json(call(login("admin"), get(url(a))));

        assertThat(result.path("platformEnabled").asBoolean()).isTrue();
        assertThat(result.path("enabled").asBoolean()).isFalse();
        assertThat(matchingSettings.orgEnabled(a.getId())).isFalse();
    }

    @Test
    void adminCanOptInAndOutAndEachChangedValueIsAudited() throws Exception {
        platform(true);
        long before = auditCount(a, "ORG_SETTINGS");

        JsonNode on = json(call(login("admin"), put(url(a)), "{\"enabled\":true}"));

        assertThat(on.path("enabled").asBoolean()).isTrue();
        assertThat(matchingSettings.orgEnabled(a.getId())).isTrue();
        assertThat(auditCount(a, "ORG_SETTINGS")).isEqualTo(before + 1);
        assertThat(newestAudit(a).getDetails()).contains("section=matching").contains("enabled old=off new=on");

        call(login("admin"), put(url(a)), "{\"enabled\":true}");
        assertThat(auditCount(a, "ORG_SETTINGS")).isEqualTo(before + 1);

        JsonNode off = json(call(login("owner"), put(url(a)), "{\"enabled\":false}"));
        assertThat(off.path("enabled").asBoolean()).isFalse();
        assertThat(newestAudit(a).getDetails()).contains("enabled old=on new=off");
    }

    @Test
    void platformOffDisablesTheSectionAndRefusesWrites() throws Exception {
        platform(false);

        JsonNode result = json(call(login("admin"), get(url(a))));

        assertThat(result.path("platformEnabled").asBoolean()).isFalse();
        assertCode(call(login("admin"), put(url(a)), "{\"enabled\":true}"), 409, "MATCHING_PLATFORM_OFF");
        assertThat(matchingSettings.orgEnabled(a.getId())).isFalse();
    }

    @Test
    void coverageCountsOnlyActiveConsultantsWithTheMatchingFeatureInThisOrganization() throws Exception {
        platform(true);
        ConsultantProfile one = consultant(a, c1, "Anika Khan", "ACTIVE");
        ConsultantProfile two = consultant(a, c2, "Anita Rao", "ACTIVE");
        ConsultantProfile elsewhere = consultant(b, bMember, "Bea Member", "ACTIVE");
        license(a, one, true);
        license(a, two, false);
        license(b, elsewhere, true);

        JsonNode result = json(call(login("admin"), get(url(a))));

        assertThat(result.path("licensed").path("consultants").asInt()).isEqualTo(1);
        assertThat(result.path("licensed").path("total").asInt()).isEqualTo(2);
        assertThat(result.path("licensed").path("featureName").asText()).isEqualTo("AI job matching");
    }

    @Test
    void onlyAnOrgSettingsManagerOfTheSameTenantCanReadOrWrite() throws Exception {
        platform(true);
        for (String who : new String[] { "plain", "c1", "spec", "hr", "bowner" }) {
            assertGeneric404(call(login(who), get(url(a))), who + " read");
            assertGeneric404(call(login(who), put(url(a)), "{\"enabled\":true}"), who + " write");
        }
        assertGeneric404(call(login("bowner"), get(url(a))), "other tenant, my id");
        assertStatus(call(login("bowner"), put(url(b)), "{\"enabled\":true}"), 200);
        assertThat(matchingSettings.orgEnabled(a.getId())).isFalse();
        assertThat(matchingSettings.orgEnabled(b.getId())).isTrue();
    }

    private ConsultantProfile consultant(Organization organization, com.dossier.api.domain.org.OrgMember seat, String name, String status) {
        ConsultantProfile profile = new ConsultantProfile();
        profile.setOrgId(organization.getId());
        profile.setDisplayName(name);
        profile.setEmail(name.toLowerCase().replace(' ', '.') + "@example.test");
        profile.setMemberId(seat.getId());
        profile.setStatus(status);
        return consultants.saveAndFlush(profile);
    }

    private void license(Organization organization, ConsultantProfile consultant, boolean withMatching) {
        String code = "MATCH-" + System.nanoTime() + "-" + consultant.getId();
        Instant now = Instant.now();
        Product base = new Product();
        base.setCode(code);
        base.setName("Base " + code);
        base.setKind("BASE_LICENSE");
        base.setActive(true);
        base.setSortOrder(1);
        base.setDemoData(true);
        base.setCreatedAt(now);
        base = products.save(base);
        ConsultantLicense license = new ConsultantLicense();
        license.setOrgId(organization.getId());
        license.setConsultantId(consultant.getId());
        license.setStatus("ACTIVE");
        license.setBaseProductId(base.getId());
        license.setBaseAmountMinor(100L);
        license.setStartsAt(now.minus(30, ChronoUnit.DAYS));
        license = licenses.saveAndFlush(license);
        if (!withMatching) return;
        Product addon = new Product();
        addon.setCode(code + "-FEAT");
        addon.setName("Matching " + code);
        addon.setKind("FEATURE");
        addon.setFeatureKey(OpportunityMatchingEntitlementService.FEATURE);
        addon.setActive(true);
        addon.setSortOrder(2);
        addon.setDemoData(true);
        addon.setCreatedAt(now);
        addon = products.save(addon);
        LicenseFeature feature = new LicenseFeature();
        feature.setOrgId(organization.getId());
        feature.setLicenseId(license.getId());
        feature.setFeatureKey(OpportunityMatchingEntitlementService.FEATURE);
        feature.setProductId(addon.getId());
        feature.setUnitAmountMinor(100L);
        feature.setQuantity(1);
        feature.setStartsAt(now.minus(30, ChronoUnit.DAYS));
        feature.setLive(true);
        licenseFeatures.saveAndFlush(feature);
    }
}
