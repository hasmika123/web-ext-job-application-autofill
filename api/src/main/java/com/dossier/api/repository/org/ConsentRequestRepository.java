package com.dossier.api.repository.org;

import com.dossier.api.domain.org.ConsentRequest;
import java.util.Optional;
import org.springframework.data.repository.Repository;

/** Org-scoped access to cooldown records for consent requests. */
public interface ConsentRequestRepository extends Repository<ConsentRequest, Long> {
    <S extends ConsentRequest> S save(S request);

    Optional<ConsentRequest> findFirstByOrgIdAndMemberIdAndFeatureKeyOrderByCreatedAtDesc(Long orgId, Long memberId, String featureKey);
}
