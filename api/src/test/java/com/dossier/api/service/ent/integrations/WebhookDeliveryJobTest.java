package com.dossier.api.service.ent.integrations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dossier.api.domain.ent.ops.OrgWebhook;
import com.dossier.api.domain.ent.ops.OrgWebhookDelivery;
import com.dossier.api.domain.org.OrgMember;
import com.dossier.api.repository.ent.ops.OrgWebhookDeliveryRepository;
import com.dossier.api.repository.org.OrgMemberRepository;
import com.dossier.api.repository.org.OrganizationRepository;
import com.dossier.api.service.NotificationService;
import com.dossier.api.service.privacy.JobLeaseService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class WebhookDeliveryJobTest {

    private static final Instant NOW = Instant.parse("2026-12-21T09:00:00Z");

    private OrgWebhookDeliveryRepository deliveries;
    private OrgWebhookService webhooks;
    private WebhookDeliverySender sender;
    private OrgWebhook webhook;
    private OrgWebhookDelivery delivery;
    private WebhookDeliveryJob job;

    @BeforeEach
    void setUp() {
        JobLeaseService leases = mock(JobLeaseService.class);
        OrganizationRepository organizations = mock(OrganizationRepository.class);
        deliveries = mock(OrgWebhookDeliveryRepository.class);
        webhooks = mock(OrgWebhookService.class);
        sender = mock(WebhookDeliverySender.class);
        webhook = new OrgWebhook();
        webhook.setId(12L);
        webhook.setOrgId(7L);
        webhook.setName("Recruiting sink");
        webhook.setStatus("ACTIVE");
        webhook.setFailureCount(0);
        webhook.setUrl("");
        delivery = new OrgWebhookDelivery();
        delivery.setId(22L);
        delivery.setOrgId(7L);
        delivery.setWebhookId(12L);
        delivery.setEventId("event-1");
        delivery.setPayloadJson("{}");
        delivery.setStatus("PENDING");
        delivery.setAttempt(0);
        delivery.setNextAttemptAt(NOW);
        when(webhooks.findForDelivery(7L, 12L)).thenReturn(Optional.of(webhook));
        when(webhooks.decryptSecret(webhook)).thenReturn("secret");
        when(deliveries.findTop50ByOrgIdAndStatusAndNextAttemptAtLessThanEqualOrderByNextAttemptAtAsc(7L, "PENDING", NOW)).thenReturn(List.of(delivery));
        when(sender.send("", "secret", "event-1", "{}")).thenReturn(new WebhookDeliverySender.Result(500, 10, "HTTP_500"));
        job = new WebhookDeliveryJob(leases, organizations, deliveries, webhooks, sender, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void keepsTheDocumentedFiveRetryDelaysBeforeDeadLettering() {
        Duration[] delays = { Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(30), Duration.ofHours(2), Duration.ofHours(12) };

        for (int i = 0; i < delays.length; i++) {
            job.processOrg(7L, NOW);
            assertThat(delivery.getStatus()).isEqualTo("PENDING");
            assertThat(delivery.getAttempt()).isEqualTo(i + 1);
            assertThat(delivery.getNextAttemptAt()).isEqualTo(NOW.plus(delays[i]));
            delivery.setNextAttemptAt(NOW);
        }

        job.processOrg(7L, NOW);

        assertThat(delivery.getStatus()).isEqualTo("DEAD");
        assertThat(delivery.getAttempt()).isEqualTo(6);
        assertThat(webhook.getFailureCount()).isEqualTo(1);
    }

    @Test
    void notifiesOrganizationScopedIntegrationManagersWhenTheWebhookIsFailed() {
        webhook.setFailureCount(9);
        delivery.setAttempt(5);
        OrgMember manager = mock(OrgMember.class);
        when(manager.getUserId()).thenReturn(99L);
        OrgMemberRepository members = mock(OrgMemberRepository.class);
        NotificationService notifications = mock(NotificationService.class);
        when(members.findByOrgIdAndPermissionKeyAndScopeAndStatus(any(), any(), any(), any())).thenReturn(List.of(manager));
        job.setFailureNoticeDependencies(members, notifications);

        job.processOrg(7L, NOW);

        assertThat(webhook.getStatus()).isEqualTo("FAILED");
        assertThat(webhook.getFailureCount()).isEqualTo(10);
        verify(notifications).publish(any(), any(), any());
    }
}
