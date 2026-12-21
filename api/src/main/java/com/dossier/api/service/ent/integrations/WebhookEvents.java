package com.dossier.api.service.ent.integrations;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The only outbound event names accepted by organization webhooks. */
public final class WebhookEvents {

    public static final List<String> ALL = List.of(
        "member.joined", "member.left", "license.changed", "usage.threshold", "match.assigned", "match.accepted",
        "submission.recorded", "interview.confirmed", "offer.extended", "offer.accepted", "placement.started",
        "placement.ended", "approval.decided", "escalation.raised", "hostname.activated"
    );
    public static final Set<String> ALLOWED = Set.copyOf(ALL);

    private WebhookEvents() {}

    public static List<Map<String, Object>> catalogue() {
        return ALL.stream().map(key -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("key", key);
            row.put("sample", Map.of("id", "event-id", "type", key, "createdAt", "2026-01-01T00:00:00Z", "orgId", 1, "data", Map.of()));
            return row;
        }).toList();
    }
}
