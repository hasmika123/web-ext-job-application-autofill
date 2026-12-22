package com.dossier.api.repository.ent;

import com.dossier.api.domain.ent.AdminBreakGlassGrant;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/** Organization-scoped support grants. Expired rows remain for the audit history. */
@Repository
public interface AdminBreakGlassGrantRepository extends JpaRepository<AdminBreakGlassGrant, Long> {

    @Query(
        "select g from AdminBreakGlassGrant g where g.adminLogin = :adminLogin and g.orgId = :orgId " +
        "and g.revokedAt is null and g.expiresAt > :now order by g.createdAt desc"
    )
    Optional<AdminBreakGlassGrant> findActive(
        @Param("adminLogin") String adminLogin,
        @Param("orgId") Long orgId,
        @Param("now") Instant now
    );

    @Query(
        "select g from AdminBreakGlassGrant g " +
        "where (:adminLogin is null or lower(g.adminLogin) like lower(concat('%', :adminLogin, '%'))) " +
        "and (:orgId is null or g.orgId = :orgId) " +
        "and (:fromTime is null or g.createdAt >= :fromTime) " +
        "and (:toTime is null or g.createdAt < :toTime) " +
        "and (:status is null or " +
        "(:status = 'ACTIVE' and g.revokedAt is null and g.expiresAt > :now) or " +
        "(:status = 'EXPIRED' and g.revokedAt is null and g.expiresAt <= :now) or " +
        "(:status = 'REVOKED' and g.revokedAt is not null)) " +
        "order by g.createdAt desc, g.id desc"
    )
    Page<AdminBreakGlassGrant> findLog(
        @Param("adminLogin") String adminLogin,
        @Param("orgId") Long orgId,
        @Param("status") String status,
        @Param("fromTime") Instant fromTime,
        @Param("toTime") Instant toTime,
        @Param("now") Instant now,
        Pageable pageable
    );
}
