package com.dossier.api.service.ent.integrations;

import com.dossier.api.domain.ent.ops.OrgWebhook;
import com.dossier.api.domain.ent.ops.OrgWebhookDelivery;
import com.dossier.api.domain.enumeration.NotificationKind;
import com.dossier.api.domain.enumeration.OrgMemberStatus;
import com.dossier.api.domain.enumeration.PermissionScope;
import com.dossier.api.repository.ent.ops.OrgWebhookDeliveryRepository;
import com.dossier.api.repository.org.OrgMemberRepository;
import com.dossier.api.repository.org.OrganizationRepository;
import com.dossier.api.service.ent.TenantScoped;
import com.dossier.api.service.NotificationService;
import com.dossier.api.service.privacy.JobLeaseService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Sends due webhook rows in bounded batches and applies the documented retry ladder. */
@Component
public class WebhookDeliveryJob {

    static final String LEASE = "ent-webhook-delivery";
    private static final Duration LEASE_TTL = Duration.ofMinutes(5);
    private static final Duration[] RETRIES = { Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(30), Duration.ofHours(2), Duration.ofHours(12) };

    private final JobLeaseService leases;
    private final OrganizationRepository organizations;
    private final OrgWebhookDeliveryRepository deliveries;
    private final OrgWebhookService webhooks;
    private final WebhookDeliverySender sender;
    private final Clock clock;
    private OrgMemberRepository members;
    private NotificationService notifications;

    @Autowired
    public WebhookDeliveryJob(JobLeaseService leases, OrganizationRepository organizations, OrgWebhookDeliveryRepository deliveries, OrgWebhookService webhooks, WebhookDeliverySender sender) {
        this(leases, organizations, deliveries, webhooks, sender, Clock.systemUTC());
    }

    WebhookDeliveryJob(JobLeaseService leases, OrganizationRepository organizations, OrgWebhookDeliveryRepository deliveries, OrgWebhookService webhooks, WebhookDeliverySender sender, Clock clock) {
        this.leases = leases;
        this.organizations = organizations;
        this.deliveries = deliveries;
        this.webhooks = webhooks;
        this.sender = sender;
        this.clock = clock;
    }

    @Autowired(required = false)
    void setFailureNoticeDependencies(OrgMemberRepository members, NotificationService notifications) {
        this.members = members;
        this.notifications = notifications;
    }

    @Scheduled(fixedDelayString = "${dossier.ent.webhook-delivery-delay-ms:30000}", initialDelayString = "${dossier.ent.webhook-delivery-initial-delay-ms:30000}")
    public void scheduled() { runOnce(Instant.now(clock)); }

    Optional<Pass> runOnce(Instant now) {
        return leases.withLease(LEASE, LEASE_TTL, now, () -> {
            var ids = new ArrayList<Long>();
            TenantScoped.unscoped(() -> ids.addAll(organizations.findAllOrgIds()));
            int delivered = 0, retried = 0, dead = 0;
            for (Long orgId : ids) {
                Counts counts = TenantScoped.get(orgId, () -> processOrg(orgId, now));
                delivered += counts.delivered;
                retried += counts.retried;
                dead += counts.dead;
            }
            return new Pass(delivered, retried, dead);
        }, pass -> "delivered=" + pass.delivered() + ",retried=" + pass.retried() + ",dead=" + pass.dead());
    }

    @Transactional
    Counts processOrg(Long orgId, Instant now) {
        int delivered = 0, retried = 0, dead = 0;
        for (OrgWebhookDelivery delivery : deliveries.findTop50ByOrgIdAndStatusAndNextAttemptAtLessThanEqualOrderByNextAttemptAtAsc(orgId, "PENDING", now)) {
            Outcome outcome = send(orgId, delivery, now);
            if (outcome == Outcome.DELIVERED) delivered++;
            else if (outcome == Outcome.RETRIED) retried++;
            else dead++;
        }
        return new Counts(delivered, retried, dead);
    }

    private Outcome send(Long orgId, OrgWebhookDelivery delivery, Instant now) {
        Optional<OrgWebhook> maybeWebhook = webhooks.findForDelivery(orgId, delivery.getWebhookId());
        if (maybeWebhook.isEmpty()) {
            delivery.setStatus("DEAD");
            delivery.setError("WEBHOOK_NOT_FOUND");
            delivery.setNextAttemptAt(now);
            deliveries.save(delivery);
            return Outcome.DEAD;
        }
        if (!"ACTIVE".equals(maybeWebhook.get().getStatus())) {
            if ("FAILED".equals(maybeWebhook.get().getStatus())) {
                delivery.setStatus("DEAD");
                delivery.setError("WEBHOOK_FAILED");
                delivery.setNextAttemptAt(now);
                deliveries.save(delivery);
                return Outcome.DEAD;
            }
            delivery.setNextAttemptAt(now.plus(Duration.ofMinutes(5)));
            deliveries.save(delivery);
            return Outcome.RETRIED;
        }
        OrgWebhook webhook = maybeWebhook.get();
        WebhookDeliverySender.Result result;
        try {
            result = sender.send(webhook.getUrl(), webhooks.decryptSecret(webhook), delivery.getEventId(), delivery.getPayloadJson());
        } catch (RuntimeException e) {
            result = new WebhookDeliverySender.Result(null, 0, e.getClass().getSimpleName());
        }
        int attempt = (delivery.getAttempt() == null ? 0 : delivery.getAttempt()) + 1;
        delivery.setAttempt(attempt);
        delivery.setResponseStatus(result.status());
        delivery.setResponseMs((int) Math.min(Integer.MAX_VALUE, result.responseMs()));
        delivery.setError(result.error());
        webhook.setLastDeliveryAt(now);
        webhook.setLastStatus(result.status());
        if (result.delivered()) {
            delivery.setStatus("DELIVERED");
            delivery.setDeliveredAt(now);
            delivery.setNextAttemptAt(now);
            webhook.setFailureCount(0);
            deliveries.save(delivery);
            webhooks.saveDeliveryState(webhook);
            return Outcome.DELIVERED;
        }
        if (attempt > RETRIES.length) {
            delivery.setStatus("DEAD");
            delivery.setNextAttemptAt(now);
            int previousFailures = webhook.getFailureCount() == null ? 0 : webhook.getFailureCount();
            int failures = previousFailures + 1;
            webhook.setFailureCount(failures);
            if (failures >= 10 && !"FAILED".equals(webhook.getStatus())) {
                webhook.setStatus("FAILED");
                notifyFailed(webhook);
            }
            deliveries.save(delivery);
            webhooks.saveDeliveryState(webhook);
            return Outcome.DEAD;
        }
        delivery.setStatus("PENDING");
        delivery.setNextAttemptAt(now.plus(RETRIES[attempt - 1]));
        deliveries.save(delivery);
        webhooks.saveDeliveryState(webhook);
        return Outcome.RETRIED;
    }

    private void notifyFailed(OrgWebhook webhook) {
        if (members == null || notifications == null) return;
        for (var member : members.findByOrgIdAndPermissionKeyAndScopeAndStatus(webhook.getOrgId(), OrgWebhookService.MANAGE, PermissionScope.ORG, OrgMemberStatus.ACTIVE)) {
            if (member.getUserId() == null) continue;
            notifications.publish(
                NotificationKind.SYSTEM,
                member.getUserId(),
                new NotificationService.Payload(
                    webhook.getName() + " webhook needs attention",
                    "Delivery has failed 10 times in a row. Kiwiply paused the webhook.",
                    "/w/admin/integrations",
                    null,
                    "webhook:" + webhook.getId(),
                    "webhook-failed:" + webhook.getId(),
                    null,
                    false,
                    null
                )
            );
        }
    }

    enum Outcome { DELIVERED, RETRIED, DEAD }
    record Counts(int delivered, int retried, int dead) {}
    public record Pass(int delivered, int retried, int dead) {}
}
