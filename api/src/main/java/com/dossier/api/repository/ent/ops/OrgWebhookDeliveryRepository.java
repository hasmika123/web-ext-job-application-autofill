package com.dossier.api.repository.ent.ops;

import com.dossier.api.domain.ent.ops.OrgWebhookDelivery;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.Repository;

/** Tenant-first access to webhook delivery history and due rows. */
public interface OrgWebhookDeliveryRepository extends Repository<OrgWebhookDelivery, Long> {
    <S extends OrgWebhookDelivery> S save(S entity);
    <S extends OrgWebhookDelivery> S saveAndFlush(S entity);
    Optional<OrgWebhookDelivery> findByOrgIdAndId(Long orgId, Long id);
    Page<OrgWebhookDelivery> findByOrgIdAndWebhookIdOrderByCreatedAtDesc(Long orgId, Long webhookId, Pageable pageable);
    List<OrgWebhookDelivery> findTop50ByOrgIdAndStatusAndNextAttemptAtLessThanEqualOrderByNextAttemptAtAsc(Long orgId, String status, Instant now);
}
