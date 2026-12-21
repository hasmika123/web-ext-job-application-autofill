package com.dossier.api.repository.org;

import com.dossier.api.domain.org.OrgFeatureConsent;
import java.util.List;
import java.util.Optional;
import org.springframework.data.repository.Repository;

/** Org-scoped access to per-feature consent; every lookup starts with the organization id. */
public interface OrgFeatureConsentRepository extends Repository<OrgFeatureConsent, Long> {
    <S extends OrgFeatureConsent> S save(S consent);

    Optional<OrgFeatureConsent> findByOrgIdAndId(Long orgId, Long id);

    List<OrgFeatureConsent> findByOrgIdAndMemberIdAndFeatureKeyAndRevokedAtIsNull(
        Long orgId,
        Long memberId,
        String featureKey
    );

    List<OrgFeatureConsent> findByOrgIdAndMemberIdAndRevokedAtIsNull(Long orgId, Long memberId);

    List<OrgFeatureConsent> findByOrgIdAndGrantedToMemberIdAndRevokedAtIsNull(Long orgId, Long grantedToMemberId);
}
