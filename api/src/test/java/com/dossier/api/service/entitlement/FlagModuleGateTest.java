package com.dossier.api.service.entitlement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.dossier.api.domain.ent.billing.Product;
import com.dossier.api.repository.catalog.ProductRepository;
import com.dossier.api.repository.sub.ProductPriceRepository;
import com.dossier.api.service.ent.TenantModule;
import com.dossier.api.service.ent.TenantModules;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

class FlagModuleGateTest {

    private static final long ORG = 17L;
    private static final String MODULE = FeatureKeys.MODULE_TALENT_MARKETING;
    private static final Instant NOW = Instant.parse("2026-12-20T12:00:00Z");

    private TenantModules modules;
    private ProductRepository products;
    private ProductPriceRepository prices;
    private ObjectProvider<ModuleLicenseSource> sources;
    private ModuleLicenseSource source;
    private FlagModuleGate gate;
    private Product product;

    @BeforeEach
    void setUp() {
        modules = mock(TenantModules.class);
        products = mock(ProductRepository.class);
        prices = mock(ProductPriceRepository.class);
        sources = mock(ObjectProvider.class);
        source = mock(ModuleLicenseSource.class);
        gate = new FlagModuleGate(modules, products, prices, sources);

        product = new Product();
        product.setId(40L);
        product.setCode("MOD_TALENT_MARKETING");
        product.setKind("ORG_MODULE");
        product.setActive(true);
        when(modules.isOn(TenantModule.MARKETING, ORG)).thenReturn(true);
        when(products.findByCode("MOD_TALENT_MARKETING")).thenReturn(Optional.of(product));
        when(prices.countActiveByProduct(40L)).thenReturn(1L);
        when(sources.getIfAvailable()).thenReturn(source);
    }

    @Test
    void requiresTheLiveLicenseSourceWhenTheModuleHasAnActiveOrgPrice() {
        when(source.hasLiveLicense(ORG, MODULE, NOW)).thenReturn(true);

        assertThat(gate.isOn(ORG, MODULE, NOW)).isTrue();

        verify(source).hasLiveLicense(ORG, MODULE, NOW);
    }

    @Test
    void turnsTheModuleOffWhenTheActiveOrgPriceHasNoLiveLicense() {
        when(source.hasLiveLicense(ORG, MODULE, NOW)).thenReturn(false);

        assertThat(gate.isOn(ORG, MODULE, NOW)).isFalse();
    }

    @Test
    void doesNotRequireALicenseBeforeTheModuleProductIsPriced() {
        when(prices.countActiveByProduct(40L)).thenReturn(0L);

        assertThat(gate.isOn(ORG, MODULE, NOW)).isTrue();

        verifyNoInteractions(source);
    }
}
