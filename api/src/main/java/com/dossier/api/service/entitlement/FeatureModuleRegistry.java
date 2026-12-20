package com.dossier.api.service.entitlement;

import java.util.Map;
import java.util.Optional;

/** The feature-to-module mapping currently expressible by the catalog in this checkout. */
public final class FeatureModuleRegistry {
    private static final Map<String, String> MODULE_BY_FEATURE = Map.of(
        FeatureKeys.MARKETING_ASSISTED_APPLICATIONS, FeatureKeys.MODULE_TALENT_MARKETING,
        FeatureKeys.MODULE_TALENT_MARKETING, FeatureKeys.MODULE_TALENT_MARKETING
    );

    private FeatureModuleRegistry() {}

    public static Optional<String> moduleFor(String featureKey) {
        return Optional.ofNullable(MODULE_BY_FEATURE.get(featureKey));
    }
}
