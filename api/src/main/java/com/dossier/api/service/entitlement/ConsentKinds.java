package com.dossier.api.service.entitlement;

/** Consent dependency keys from the enterprise feature catalog. */
public final class ConsentKinds {
    public static final String ACT_FOR = FeatureKeys.CONSENT_ACT_FOR;
    public static final String RESUME_EDIT = FeatureKeys.CONSENT_RESUME_EDIT;
    public static final String RESUME_VIEW_ORG = FeatureKeys.CONSENT_RESUME_VIEW_ORG;
    public static final String AI_TAILORING = FeatureKeys.CONSENT_AI_TAILORING;
    public static final String AI_OPTIMIZATION = FeatureKeys.CONSENT_AI_OPTIMIZATION;
    public static final String MARKETING_ASSIST = FeatureKeys.CONSENT_MARKETING_ASSIST;

    private ConsentKinds() {}
}
