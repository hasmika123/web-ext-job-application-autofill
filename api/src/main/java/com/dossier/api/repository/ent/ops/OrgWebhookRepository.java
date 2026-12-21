package com.dossier.api.repository.ent.ops;

import com.dossier.api.domain.ent.ops.OrgWebhook;
import java.util.List;
import java.util.Optional;
import org.springframework.data.repository.Repository;

/** Tenant-first access to organization webhooks. */
public interface OrgWebhookRepository extends Repository<OrgWebhook, Long> {
    <S extends OrgWebhook> S save(S entity);
    <S extends OrgWebhook> S saveAndFlush(S entity);
    Optional<OrgWebhook> findByOrgIdAndId(Long orgId, Long id);
    List<OrgWebhook> findByOrgIdAndStatusNot(Long orgId, String status);
    List<OrgWebhook> findByOrgIdAndStatusIn(Long orgId, List<String> statuses);
    long countByOrgIdAndStatusNot(Long orgId, String status);
}
