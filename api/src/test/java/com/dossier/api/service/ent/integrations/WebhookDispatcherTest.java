package com.dossier.api.service.ent.integrations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.dossier.api.domain.ent.ops.OrgWebhook;
import com.dossier.api.domain.ent.ops.OrgWebhookDelivery;
import com.dossier.api.repository.ent.ops.OrgWebhookDeliveryRepository;
import com.dossier.api.repository.ent.ops.OrgWebhookRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class WebhookDispatcherTest {

    @Test
    void queuesOnlyMatchingEventsAndStoresAConsentProjection() throws Exception {
        OrgWebhookRepository webhooks = mock(OrgWebhookRepository.class);
        OrgWebhookDeliveryRepository deliveries = mock(OrgWebhookDeliveryRepository.class);
        ObjectMapper json = new ObjectMapper();
        OrgWebhook webhook = new OrgWebhook();
        webhook.setId(4L);
        webhook.setOrgId(9L);
        webhook.setStatus("ACTIVE");
        webhook.setEventsJson("[\"submission.recorded\"]");
        when(webhooks.findByOrgIdAndStatusIn(9L, List.of("ACTIVE"))).thenReturn(List.of(webhook));

        WebhookDispatcher dispatcher = new WebhookDispatcher(webhooks, deliveries, json, Clock.fixed(Instant.parse("2026-12-21T09:00:00Z"), ZoneOffset.UTC));
        dispatcher.on(new OrgDomainEvent(9L, "submission.recorded", "submission", "55", Map.of(
            "resumeText", "private resume text",
            "rates", "private rate",
            "email", "person@example.com",
            "title", "Backend engineer"
        )));
        dispatcher.on(new OrgDomainEvent(9L, "offer.extended", "offer", "66", Map.of("title", "not selected")));

        ArgumentCaptor<OrgWebhookDelivery> captor = ArgumentCaptor.forClass(OrgWebhookDelivery.class);
        verify(deliveries).save(captor.capture());
        OrgWebhookDelivery delivery = captor.getValue();
        assertThat(delivery.getOrgId()).isEqualTo(9L);
        assertThat(delivery.getWebhookId()).isEqualTo(4L);
        assertThat(delivery.getEventType()).isEqualTo("submission.recorded");
        assertThat(delivery.getStatus()).isEqualTo("PENDING");
        JsonNode payload = json.readTree(delivery.getPayloadJson());
        assertThat(payload.path("data").path("title").asText()).isEqualTo("Backend engineer");
        assertThat(payload.path("data").has("resumeText")).isFalse();
        assertThat(payload.path("data").has("rates")).isFalse();
        assertThat(payload.path("data").has("email")).isFalse();
    }

    @Test
    void ignoresAnEventOutsideTheAllowList() {
        OrgWebhookRepository webhooks = mock(OrgWebhookRepository.class);
        OrgWebhookDeliveryRepository deliveries = mock(OrgWebhookDeliveryRepository.class);
        WebhookDispatcher dispatcher = new WebhookDispatcher(webhooks, deliveries, new ObjectMapper());

        dispatcher.on(new OrgDomainEvent(9L, "internal.debug", "debug", "1", Map.of()));

        verifyNoInteractions(webhooks, deliveries);
    }
}
