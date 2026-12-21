package com.dossier.api.web.rest.ent;

import com.dossier.api.service.dto.ent.OrgWebhookDTO;
import com.dossier.api.service.dto.ent.OrgWebhookDTO.CreateRequest;
import com.dossier.api.service.dto.ent.OrgWebhookDTO.Created;
import com.dossier.api.service.dto.ent.OrgWebhookDTO.Delivery;
import com.dossier.api.service.dto.ent.OrgWebhookDTO.DeliveryPage;
import com.dossier.api.service.dto.ent.OrgWebhookDTO.Rotated;
import com.dossier.api.service.dto.ent.OrgWebhookDTO.TestResult;
import com.dossier.api.service.dto.ent.OrgWebhookDTO.UpdateRequest;
import com.dossier.api.service.dto.ent.OrgWebhookDTO.Webhook;
import com.dossier.api.service.ent.integrations.OrgWebhookService;
import com.dossier.api.service.ent.integrations.WebhookEvents;
import com.dossier.api.service.org.OrgMembership;
import com.dossier.api.web.rest.org.OrgPermissionRequired;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Outbound webhook management for the organization Integrations page. */
@RestController("entOrgIntegrationsResource")
@RequestMapping("/api/orgs/{orgId}/integrations")
@Tag(name = "org-integrations", description = "Organization-owned outbound webhooks.")
public class OrgIntegrationsResource {

    private final OrgWebhookService service;

    public OrgIntegrationsResource(OrgWebhookService service) { this.service = service; }

    @GetMapping("/webhooks")
    @OrgPermissionRequired
    public List<Webhook> webhooks(@RequestAttribute(OrgPermissionRequired.MEMBERSHIP_ATTRIBUTE) OrgMembership me) { return service.list(me); }

    @PostMapping("/webhooks")
    @OrgPermissionRequired
    @Operation(summary = "Create an outbound webhook; the secret is returned once")
    public Created create(@RequestAttribute(OrgPermissionRequired.MEMBERSHIP_ATTRIBUTE) OrgMembership me, @RequestBody CreateRequest request) { return service.create(me, request); }

    @PatchMapping("/webhooks/{id}")
    @OrgPermissionRequired
    public Webhook update(
        @RequestAttribute(OrgPermissionRequired.MEMBERSHIP_ATTRIBUTE) OrgMembership me,
        @PathVariable Long id,
        @RequestHeader(name = "If-Match", required = false) String ifMatch,
        @RequestBody UpdateRequest request
    ) { return service.update(me, id, request, parseVersion(ifMatch)); }

    @PostMapping("/webhooks/{id}/rotate-secret")
    @OrgPermissionRequired
    public Rotated rotate(@RequestAttribute(OrgPermissionRequired.MEMBERSHIP_ATTRIBUTE) OrgMembership me, @PathVariable Long id) { return service.rotateSecret(me, id); }

    @PostMapping("/webhooks/{id}/test")
    @OrgPermissionRequired
    public TestResult test(@RequestAttribute(OrgPermissionRequired.MEMBERSHIP_ATTRIBUTE) OrgMembership me, @PathVariable Long id) { return service.test(me, id); }

    @DeleteMapping("/webhooks/{id}")
    @OrgPermissionRequired
    public void delete(@RequestAttribute(OrgPermissionRequired.MEMBERSHIP_ATTRIBUTE) OrgMembership me, @PathVariable Long id) { service.delete(me, id); }

    @GetMapping("/webhooks/{id}/deliveries")
    @OrgPermissionRequired
    public DeliveryPage deliveries(
        @RequestAttribute(OrgPermissionRequired.MEMBERSHIP_ATTRIBUTE) OrgMembership me,
        @PathVariable Long id,
        @RequestParam(required = false) String status,
        @RequestParam(defaultValue = "0") Integer page,
        @RequestParam(defaultValue = "25") Integer size
    ) { return service.deliveries(me, id, status, page, size); }

    @PostMapping("/webhooks/{id}/deliveries/{deliveryId}/redeliver")
    @OrgPermissionRequired
    public Delivery redeliver(@RequestAttribute(OrgPermissionRequired.MEMBERSHIP_ATTRIBUTE) OrgMembership me, @PathVariable Long id, @PathVariable Long deliveryId) { return service.redeliver(me, id, deliveryId); }

    @GetMapping("/events")
    @OrgPermissionRequired
    public List<Map<String, Object>> events(@RequestAttribute(OrgPermissionRequired.MEMBERSHIP_ATTRIBUTE) OrgMembership me) {
        service.requireManage(me);
        return WebhookEvents.catalogue();
    }

    private static Integer parseVersion(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String value = raw.strip().replace("\"", "");
        try { return Integer.valueOf(value); } catch (NumberFormatException e) { return null; }
    }
}
