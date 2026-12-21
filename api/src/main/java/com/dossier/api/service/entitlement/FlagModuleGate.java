package com.dossier.api.service.entitlement;

import com.dossier.api.repository.catalog.ProductRepository;
import com.dossier.api.repository.sub.ProductPriceRepository;
import com.dossier.api.service.ent.TenantModule;
import com.dossier.api.service.ent.TenantModules;
import java.time.Instant;
import java.util.Map;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Step 6 backed by the existing enterprise flag. If an ORG_MODULE product has
 * an active catalog price, the module requires a {@link ModuleLicenseSource};
 * the gate fails closed if no source is available or it has no live license.
 */
@Service
public class FlagModuleGate implements ModuleGate {

    private static final Map<String, String> PRODUCT_BY_MODULE = Map.of(FeatureKeys.MODULE_TALENT_MARKETING, "MOD_TALENT_MARKETING");

    private final TenantModules modules;
    private final ProductRepository products;
    private final ProductPriceRepository prices;
    private final ObjectProvider<ModuleLicenseSource> licenseSources;

    public FlagModuleGate(TenantModules modules) {
        this(modules, null, null, null);
    }

    @Autowired
    public FlagModuleGate(
        TenantModules modules,
        ProductRepository products,
        ProductPriceRepository prices,
        ObjectProvider<ModuleLicenseSource> licenseSources
    ) {
        this.modules = modules;
        this.products = products;
        this.prices = prices;
        this.licenseSources = licenseSources;
    }

    @Override
    public boolean isOn(Long orgId, String moduleKey, Instant now) {
        if (orgId == null || moduleKey == null) return false;
        TenantModule module = TenantModule.ofWire(moduleKey).orElse(null);
        if (module == null) {
            if (!FeatureKeys.MODULE_TALENT_MARKETING.equals(moduleKey)) return false;
            module = TenantModule.MARKETING;
        }
        if (!modules.isOn(module, orgId)) return false;
        if (products == null || prices == null) return true;

        String productCode = PRODUCT_BY_MODULE.get(moduleKey);
        if (productCode == null) return true;
        boolean priced = products.findByCode(productCode)
            .filter(p -> Boolean.TRUE.equals(p.getActive()))
            .filter(p -> "ORG_MODULE".equals(p.getKind()))
            .map(p -> prices.countActiveByProduct(p.getId()) > 0)
            .orElse(false);
        if (!priced) return true;
        ModuleLicenseSource source = licenseSources == null ? null : licenseSources.getIfAvailable();
        return source != null && source.hasLiveLicense(orgId, moduleKey, now);
    }
}
