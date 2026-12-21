package com.dossier.api.repository.ent.billing;

import com.dossier.api.domain.ent.billing.OrgModuleLicense;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Org-scoped access to {@code org_module_license}; every read takes orgId first. */
public interface OrgModuleLicenseRepository extends Repository<OrgModuleLicense, Long> {

    <S extends OrgModuleLicense> S save(S entity);

    <S extends OrgModuleLicense> S saveAndFlush(S entity);

    List<OrgModuleLicense> findByOrgIdOrderByModuleKeyAscStartsAtDesc(Long orgId);

    List<OrgModuleLicense> findByOrgIdAndModuleKeyOrderByStartsAtDesc(Long orgId, String moduleKey);

    @Query(
        "select l from OrgModuleLicense l "
            + "where l.orgId = :orgId and l.moduleKey = :moduleKey "
            + "and l.status in :statuses and l.quantity > 0 "
            + "and l.startsAt <= :now and (l.endsAt is null or l.endsAt > :now)"
    )
    List<OrgModuleLicense> findLiveByOrgIdAndModuleKey(
        @Param("orgId") Long orgId,
        @Param("moduleKey") String moduleKey,
        @Param("statuses") Collection<String> statuses,
        @Param("now") Instant now
    );
}
