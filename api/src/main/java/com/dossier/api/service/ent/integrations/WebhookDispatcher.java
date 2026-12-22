package com.dossier.api.service.ent.integrations;

import com.dossier.api.domain.ent.ops.OrgWebhook;
import com.dossier.api.domain.ent.ops.OrgWebhookDelivery;
import com.dossier.api.repository.ent.ops.OrgWebhookDeliveryRepository;
import com.dossier.api.repository.ent.ops.OrgWebhookRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Fans out an allow-listed, redacted event into one durable delivery row per matching active webhook. */
@Component
public class WebhookDispatcher {

    private final OrgWebhookRepository webhooks;
    private final OrgWebhookDeliveryRepository deliveries;
    private final ObjectMapper json;
    private final Clock clock;

    @Autowired
    public WebhookDispatcher(OrgWebhookRepository webhooks, OrgWebhookDeliveryRepository deliveries, ObjectMapper json) {
        this(webhooks, deliveries, json, Clock.systemUTC());
    }

    WebhookDispatcher(OrgWebhookRepository webhooks, OrgWebhookDeliveryRepository deliveries, ObjectMapper json, Clock clock) {
        this.webhooks = webhooks;
        this.deliveries = deliveries;
        this.json = json;
        this.clock = clock;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(OrgDomainEvent event) {
        if (event == null || event.orgId() == null || !WebhookEvents.ALLOWED.contains(event.type())) return;
        String eventId = UUID.randomUUID().toString();
        String payload = payload(event, eventId);
        Instant now = Instant.now(clock);
        for (OrgWebhook webhook : webhooks.findByOrgIdAndStatusIn(event.orgId(), List.of("ACTIVE"))) {
            if (!events(webhook.getEventsJson()).contains(event.type())) continue;
            OrgWebhookDelivery delivery = new OrgWebhookDelivery();
            delivery.setOrgId(event.orgId());
            delivery.setWebhookId(webhook.getId());
            delivery.setEventId(eventId);
            delivery.setEventType(event.type());
            delivery.setPayloadJson(payload);
            delivery.setAttempt(0);
            delivery.setStatus("PENDING");
            delivery.setNextAttemptAt(now);
            delivery.setCreatedAt(now);
            deliveries.save(delivery);
        }
    }

    private String payload(OrgDomainEvent event, String id) {
        try {
            return json.writeValueAsString(Map.of("id", id, "type", event.type(), "createdAt", Instant.now(clock).toString(), "orgId", event.orgId(), "data", redact(event.data(), event.type())));
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Webhook event data could not be encoded", e);
        }
    }

    private Map<String, Object> redact(Map<String, Object> data, String type) {
        if (data == null || data.isEmpty()) return Map.of();
        try {
            JsonNode node = json.valueToTree(data);
            if (node instanceof ObjectNode object) {
                for (String key : List.of("resumeText", "resume_text", "rates", "hourlyRate", "salary", "phone", "contactPhone")) object.remove(key);
                if (!type.startsWith("member.")) for (String key : List.of("email", "emailAddress", "workEmail")) object.remove(key);
                return json.convertValue(object, Map.class);
            }
        } catch (IllegalArgumentException ignored) { /* empty projection is safer than leaking a raw event */ }
        return Map.of();
    }

    private List<String> events(String raw) {
        try { return json.readValue(raw, json.getTypeFactory().constructCollectionType(List.class, String.class)); }
        catch (JsonProcessingException e) { return List.of(); }
    }
}
