package com.dossier.api.service.ent.integrations;

import com.dossier.api.domain.ent.ops.OrgWebhook;
import com.dossier.api.domain.ent.ops.OrgWebhookDelivery;
import com.dossier.api.repository.ent.ops.OrgWebhookDeliveryRepository;
import com.dossier.api.repository.ent.ops.OrgWebhookRepository;
import com.dossier.api.service.dto.ent.OrgWebhookDTO;
import com.dossier.api.service.dto.ent.OrgWebhookDTO.CreateRequest;
import com.dossier.api.service.dto.ent.OrgWebhookDTO.Created;
import com.dossier.api.service.dto.ent.OrgWebhookDTO.Rotated;
import com.dossier.api.service.dto.ent.OrgWebhookDTO.UpdateRequest;
import com.dossier.api.service.dto.ent.OrgWebhookDTO.Webhook;
import com.dossier.api.service.inbox.SecretBox;
import com.dossier.api.service.org.OrgAuditService;
import com.dossier.api.service.org.OrgException;
import com.dossier.api.service.org.OrgMembership;
import com.dossier.api.service.org.OrgNotFoundException;
import com.dossier.api.domain.enumeration.PermissionScope;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** CRUD and secret lifecycle for outbound webhooks. Delivery is handled by WebhookDeliveryJob. */
@Service
public class OrgWebhookService {

    public static final String MANAGE = "integrations.manage";
    public static final int MAX_WEBHOOKS = 20;

    private final OrgWebhookRepository webhooks;
    private final OrgWebhookDeliveryRepository deliveries;
    private final WebhookUrlGuard urls;
    private final SecretBox secrets;
    private final ObjectMapper json;
    private final OrgAuditService audit;
    private final WebhookDeliverySender sender;
    private final SecureRandom random = new SecureRandom();
    private final Clock clock;

    @Autowired
    public OrgWebhookService(OrgWebhookRepository webhooks, OrgWebhookDeliveryRepository deliveries, WebhookUrlGuard urls, SecretBox secrets, ObjectMapper json, OrgAuditService audit, WebhookDeliverySender sender) {
        this(webhooks, deliveries, urls, secrets, json, audit, sender, Clock.systemUTC());
    }

    OrgWebhookService(OrgWebhookRepository webhooks, OrgWebhookDeliveryRepository deliveries, WebhookUrlGuard urls, SecretBox secrets, ObjectMapper json, OrgAuditService audit, WebhookDeliverySender sender, Clock clock) {
        this.webhooks = webhooks;
        this.deliveries = deliveries;
        this.urls = urls;
        this.secrets = secrets;
        this.json = json;
        this.audit = audit;
        this.sender = sender;
        this.clock = clock;
    }

    public void requireManage(OrgMembership me) {
        if (me == null || me.scopeFor(MANAGE).filter(scope -> scope == PermissionScope.ORG).isEmpty()) throw new OrgNotFoundException();
    }

    @Transactional(readOnly = true)
    public List<Webhook> list(OrgMembership me) {
        requireManage(me);
        return webhooks.findByOrgIdAndStatusNot(me.orgId(), "DELETED").stream().map(this::view).toList();
    }

    @Transactional
    public Created create(OrgMembership me, CreateRequest request) {
        requireManage(me);
        if (request == null) throw invalid("WEBHOOK_BODY_INVALID", "A webhook definition is required");
        if (webhooks.countByOrgIdAndStatusNot(me.orgId(), "DELETED") >= MAX_WEBHOOKS) throw invalid("WEBHOOK_LIMIT", "This organization has reached its webhook limit");
        String name = text(request.name(), 80, "WEBHOOK_NAME_INVALID");
        WebhookUrlGuard.Checked checked = checkedUrl(request.url());
        List<String> events = validateEvents(request.events());
        if (webhooks.findByOrgIdAndStatusNot(me.orgId(), "DELETED").stream().anyMatch(row -> row.getUrl().equals(checked.uri().toString()))) throw invalid("WEBHOOK_URL_EXISTS", "That webhook URL is already connected");
        String secret = newSecret();
        OrgWebhook row = new OrgWebhook();
        Instant now = Instant.now(clock);
        row.setOrgId(me.orgId());
        row.setName(name);
        row.setUrl(checked.uri().toString());
        row.setActiveKey(activeKey(me.orgId(), row.getUrl()));
        row.setSecretEnc(encrypt(secret, row.getUrl(), me.orgId()));
        row.setEventsJson(toJson(events));
        row.setStatus("ACTIVE");
        row.setFailureCount(0);
        row.setCreatedByMemberId(me.memberId());
        row.setCreatedAt(now);
        row.setUpdatedAt(now);
        row = webhooks.saveAndFlush(row);
        audit.record(me, OrgAuditService.INTEGRATION_WEBHOOK_CREATE, OrgAuditService.TARGET_INTEGRATION, null, String.valueOf(row.getId()), "events=" + events.size());
        return new Created(view(row), secret);
    }

    @Transactional
    public Webhook update(OrgMembership me, Long id, UpdateRequest request, Integer ifMatch) {
        requireManage(me);
        OrgWebhook row = find(me, id);
        if (ifMatch != null && !ifMatch.equals(row.getVersion())) throw invalid("WEBHOOK_VERSION_CONFLICT", "The webhook changed; refresh it and try again");
        if (request == null) throw invalid("WEBHOOK_BODY_INVALID", "A webhook update is required");
        if (request.name() != null) row.setName(text(request.name(), 80, "WEBHOOK_NAME_INVALID"));
        if (request.events() != null) row.setEventsJson(toJson(validateEvents(request.events())));
        if (request.status() != null) {
            String status = request.status().strip().toUpperCase(Locale.ROOT);
            if (!Set.of("ACTIVE", "PAUSED").contains(status)) throw invalid("WEBHOOK_STATUS_INVALID", "Status must be ACTIVE or PAUSED");
            row.setStatus(status);
        }
        row.setUpdatedAt(Instant.now(clock));
        row = webhooks.saveAndFlush(row);
        audit.record(me, OrgAuditService.INTEGRATION_WEBHOOK_UPDATE, OrgAuditService.TARGET_INTEGRATION, null, String.valueOf(id), "status=" + row.getStatus());
        return view(row);
    }

    @Transactional
    public void delete(OrgMembership me, Long id) {
        requireManage(me);
        OrgWebhook row = find(me, id);
        row.setStatus("DELETED");
        row.setActiveKey(null);
        row.setUpdatedAt(Instant.now(clock));
        webhooks.save(row);
        audit.record(me, OrgAuditService.INTEGRATION_WEBHOOK_DELETE, OrgAuditService.TARGET_INTEGRATION, null, String.valueOf(id), null);
    }

    @Transactional
    public Rotated rotateSecret(OrgMembership me, Long id) {
        requireManage(me);
        OrgWebhook row = find(me, id);
        String secret = newSecret();
        row.setSecretEnc(encrypt(secret, row.getUrl(), me.orgId()));
        row.setUpdatedAt(Instant.now(clock));
        row = webhooks.saveAndFlush(row);
        audit.record(me, OrgAuditService.INTEGRATION_WEBHOOK_ROTATE, OrgAuditService.TARGET_INTEGRATION, null, String.valueOf(id), null);
        return new Rotated(view(row), secret);
    }

    public String decryptSecret(OrgWebhook row) {
        return secrets.decrypt(row.getSecretEnc(), context(row.getOrgId(), row.getUrl()));
    }

    public OrgWebhook find(OrgMembership me, Long id) {
        return webhooks.findByOrgIdAndId(me.orgId(), id).filter(row -> !"DELETED".equals(row.getStatus())).orElseThrow(OrgNotFoundException::new);
    }

    public java.util.Optional<OrgWebhook> findForDelivery(Long orgId, Long id) {
        return webhooks.findByOrgIdAndId(orgId, id).filter(row -> !"DELETED".equals(row.getStatus()));
    }

    public void saveDeliveryState(OrgWebhook row) { webhooks.save(row); }

    public OrgWebhookDTO.TestResult test(OrgMembership me, Long id) {
        requireManage(me);
        OrgWebhook row = find(me, id);
        String body = "{\"id\":\"ping-" + java.util.UUID.randomUUID() + "\",\"type\":\"ping\",\"createdAt\":\"" + Instant.now(clock) + "\",\"orgId\":" + me.orgId() + ",\"data\":{}}";
        WebhookDeliverySender.Result result = sender.send(row.getUrl(), decryptSecret(row), "ping", body);
        row.setLastDeliveryAt(Instant.now(clock));
        row.setLastStatus(result.status());
        webhooks.save(row);
        audit.record(me, OrgAuditService.INTEGRATION_WEBHOOK_TEST, OrgAuditService.TARGET_INTEGRATION, null, String.valueOf(id), "status=" + result.status());
        return new OrgWebhookDTO.TestResult(result.status(), result.responseMs());
    }

    @Transactional(readOnly = true)
    public OrgWebhookDTO.DeliveryPage deliveries(OrgMembership me, Long webhookId, String status, Integer page, Integer size) {
        requireManage(me);
        find(me, webhookId);
        int p = page == null ? 0 : Math.max(0, page);
        int n = size == null ? 25 : Math.min(100, Math.max(1, size));
        var result = deliveries.findByOrgIdAndWebhookIdOrderByCreatedAtDesc(me.orgId(), webhookId, PageRequest.of(p, n, Sort.by(Sort.Direction.DESC, "createdAt")));
        List<OrgWebhookDelivery> rows = status == null || status.isBlank() ? result.getContent() : result.getContent().stream().filter(row -> status.equalsIgnoreCase(row.getStatus())).toList();
        return new OrgWebhookDTO.DeliveryPage(rows.stream().map(this::delivery).toList(), result.getNumber(), result.getSize(), status == null || status.isBlank() ? result.getTotalElements() : rows.size(), result.hasNext());
    }

    @Transactional
    public OrgWebhookDTO.Delivery redeliver(OrgMembership me, Long webhookId, Long deliveryId) {
        requireManage(me);
        find(me, webhookId);
        OrgWebhookDelivery old = deliveries.findByOrgIdAndId(me.orgId(), deliveryId).filter(row -> webhookId.equals(row.getWebhookId())).orElseThrow(OrgNotFoundException::new);
        OrgWebhookDelivery fresh = new OrgWebhookDelivery();
        Instant now = Instant.now(clock);
        fresh.setOrgId(me.orgId());
        fresh.setWebhookId(webhookId);
        fresh.setEventId(java.util.UUID.randomUUID().toString());
        fresh.setEventType(old.getEventType());
        fresh.setPayloadJson(old.getPayloadJson());
        fresh.setAttempt(0);
        fresh.setStatus("PENDING");
        fresh.setNextAttemptAt(now);
        fresh.setCreatedAt(now);
        fresh = deliveries.save(fresh);
        audit.record(me, OrgAuditService.INTEGRATION_WEBHOOK_REDELIVER, OrgAuditService.TARGET_INTEGRATION, null, String.valueOf(webhookId), "sourceDeliveryId=" + deliveryId + " event=" + old.getEventType());
        return delivery(fresh);
    }

    private OrgWebhookDTO.Delivery delivery(OrgWebhookDelivery row) {
        return new OrgWebhookDTO.Delivery(row.getId(), row.getWebhookId(), row.getEventId(), row.getEventType(), row.getAttempt() == null ? 0 : row.getAttempt(), row.getStatus(), row.getResponseStatus(), row.getResponseMs(), row.getError(), row.getNextAttemptAt(), row.getDeliveredAt(), row.getCreatedAt());
    }

    private WebhookUrlGuard.Checked checkedUrl(String raw) {
        try { return urls.check(raw); }
        catch (WebhookUrlGuard.UrlNotAllowedException e) { throw invalid("URL_NOT_ALLOWED", "That webhook URL is not allowed", Map.of("reason", e.reason())); }
    }

    private List<String> validateEvents(List<String> raw) {
        List<String> events = raw == null ? List.of() : raw.stream().filter(java.util.Objects::nonNull).map(s -> s.strip()).filter(s -> !s.isBlank()).distinct().toList();
        if (events.isEmpty() || !WebhookEvents.ALLOWED.containsAll(events)) throw invalid("WEBHOOK_EVENTS_INVALID", "Choose one or more events from the event catalogue");
        return events;
    }

    private Webhook view(OrgWebhook row) {
        return new Webhook(row.getId(), row.getName(), row.getUrl(), events(row.getEventsJson()), row.getStatus(), row.getFailureCount() == null ? 0 : row.getFailureCount(), row.getLastDeliveryAt(), row.getLastStatus(), row.getCreatedAt(), row.getVersion());
    }

    private List<String> events(String raw) {
        try { return json.readValue(raw, new TypeReference<>() {}); }
        catch (JsonProcessingException e) { return List.of(); }
    }

    private String toJson(List<String> events) {
        try { return json.writeValueAsString(events); }
        catch (JsonProcessingException e) { throw invalid("WEBHOOK_EVENTS_INVALID", "Webhook events could not be encoded"); }
    }

    private String encrypt(String secret, String url, Long orgId) {
        try { return secrets.encrypt(secret, context(orgId, url)); }
        catch (SecretBox.SecretBoxException e) { throw new OrgException(503, "INTEGRATION_SECRET_UNAVAILABLE", "Webhook secrets are temporarily unavailable", Map.of()); }
    }

    private String newSecret() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return "kw_" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String context(Long orgId, String url) { return "org-webhook:" + orgId + ":" + url; }
    private static String activeKey(Long orgId, String url) { return orgId + ":" + url; }

    private static String text(String raw, int max, String code) {
        String value = raw == null ? "" : raw.strip();
        if (value.isEmpty() || value.length() > max) throw invalid(code, "The webhook name is required and must be at most " + max + " characters");
        return value;
    }

    private static OrgException invalid(String code, String message) { return OrgException.coded(422, code, message, Map.of()); }
    private static OrgException invalid(String code, String message, Map<String, Object> extra) { return OrgException.coded(422, code, message, extra); }
}
