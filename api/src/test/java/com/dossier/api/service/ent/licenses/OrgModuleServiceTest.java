package com.dossier.api.service.ent.licenses;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.dossier.api.domain.ent.OrgRoleDefinition;
import com.dossier.api.domain.ent.billing.Product;
import com.dossier.api.repository.catalog.ProductRepository;
import com.dossier.api.repository.ent.OrgMemberRoleRepository;
import com.dossier.api.repository.ent.billing.LicenseQuoteRepository;
import com.dossier.api.repository.ent.billing.OrgModuleLicenseRepository;
import com.dossier.api.service.ent.consultants.ConsultantAccess;
import com.dossier.api.service.settings.SettingsService;
import com.dossier.api.service.entitlement.FeatureKeys;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class OrgModuleServiceTest {

    @Test
    void aPaidPerRoleModuleRequiresTheFutureSeatQuantityBeforeRoleWrite() {
        Product product = product();
        ProductRepository products = mock(ProductRepository.class);
        when(products.findByKindOrderBySortOrderAsc("ORG_MODULE")).thenReturn(List.of(product));
        OrgLicenseService licenses = mock(OrgLicenseService.class);
        when(licenses.prices(7L)).thenReturn(new OrgLicenseService.Prices(Map.of(), "USD", id -> 400L, id -> 900L));
        OrgMemberRoleRepository roles = mock(OrgMemberRoleRepository.class);
        when(roles.countActiveSeatsWithRoleKey(7L, "MARKETING_SPECIALIST")).thenReturn(3L);

        OrgModuleService service = new OrgModuleService(
            products,
            mock(OrgModuleLicenseRepository.class),
            mock(LicenseQuoteRepository.class),
            roles,
            licenses,
            mock(ConsultantAccess.class),
            mock(SettingsService.class),
            new ObjectMapper()
        );

        OrgRoleDefinition role = new OrgRoleDefinition();
        role.setRoleKey("MARKETING_SPECIALIST");
        List<OrgModuleService.RoleQuantityChange> changes = service.roleQuantityChanges(7L, List.of(), List.of(role));

        assertThat(changes).singleElement().satisfies(change -> {
            assertThat(change.moduleKey()).isEqualTo(FeatureKeys.MODULE_TALENT_MARKETING);
            assertThat(change.targetQuantity()).isEqualTo(4);
        });
    }

    @Test
    void aFreeByFlagModuleDoesNotBlockAChangedRole() {
        Product product = product();
        ProductRepository products = mock(ProductRepository.class);
        when(products.findByKindOrderBySortOrderAsc("ORG_MODULE")).thenReturn(List.of(product));
        OrgLicenseService licenses = mock(OrgLicenseService.class);
        when(licenses.prices(7L)).thenReturn(new OrgLicenseService.Prices(Map.of(), "USD", id -> null, id -> null));

        OrgModuleService service = new OrgModuleService(
            products,
            mock(OrgModuleLicenseRepository.class),
            mock(LicenseQuoteRepository.class),
            mock(OrgMemberRoleRepository.class),
            licenses,
            mock(ConsultantAccess.class),
            mock(SettingsService.class),
            new ObjectMapper()
        );

        OrgRoleDefinition role = new OrgRoleDefinition();
        role.setRoleKey("MARKETING_SPECIALIST");
        assertThat(service.roleQuantityChanges(7L, List.of(), List.of(role))).isEmpty();
    }

    private static Product product() {
        Product product = new Product();
        product.setId(40L);
        product.setCode("MOD_TALENT_MARKETING");
        product.setName("Talent marketing workspace");
        product.setKind("ORG_MODULE");
        product.setFeatureKey(FeatureKeys.MODULE_TALENT_MARKETING);
        product.setQuantityBasis("PER_ROLE");
        product.setRoleKey("MARKETING_SPECIALIST");
        product.setActive(true);
        return product;
    }
}
