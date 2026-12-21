package com.dossier.api.service.dto.ent;

import java.time.Instant;
import java.util.List;

/** Wire contracts for outbound organization webhooks. Secrets are returned only by create/rotate. */
public final class OrgWebhookDTO {

    private OrgWebhookDTO() {}

    public record CreateRequest(String name, String url, List<String> events) {}
    public record UpdateRequest(String name, List<String> events, String status) {}
    public record Webhook(Long id, String name, String url, List<String> events, String status, int failureCount, Instant lastDeliveryAt, Integer lastStatus, Instant createdAt, Integer version) {}
    public record Created(Webhook webhook, String secret) {}
    public record Rotated(Webhook webhook, String secret) {}
    public record Delivery(Long id, Long webhookId, String eventId, String eventType, int attempt, String status, Integer responseStatus, Integer responseMs, String error, Instant nextAttemptAt, Instant deliveredAt, Instant createdAt) {}
    public record DeliveryPage(List<Delivery> items, int page, int size, long total, boolean hasNext) {}
    public record TestResult(Integer status, long responseMs) {}
}
