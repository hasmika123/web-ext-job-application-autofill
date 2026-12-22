package com.dossier.api.web.rest;

import com.dossier.api.security.AuthoritiesConstants;
import com.dossier.api.service.AdminMfaService;
import com.dossier.api.service.ent.AdminBreakGlassService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.Set;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Platform support access for one organization (Enterprise V2 X6.17). */
@RestController
@RequestMapping("/api/admin/orgs/{orgId}/break-glass")
@PreAuthorize("hasAuthority(\"" + AuthoritiesConstants.ADMIN + "\") and hasAuthority(\"" + AuthoritiesConstants.SUPPORT_ACCESS + "\")")
@Tag(name = "Admin break-glass support access", description = "Short-lived, MFA-stepped, allow-listed and audited organization support reads.")
public class AdminBreakGlassResource {

    private final AdminBreakGlassService service;

    public AdminBreakGlassResource(AdminBreakGlassService service) {
        this.service = service;
    }

    public record GrantRequest(String reason, Set<String> projections, String mfaToken, String mfaCode) {}

    public record ChallengeResponse(String mfaToken, java.time.Instant expiresAt) {}

    @Operation(summary = "Request a fresh support-access MFA code", description = "The code is emailed to the authenticated support admin and is bound to the BREAK_GLASS purpose.")
    @PostMapping("/challenge")
    public ChallengeResponse challenge(@PathVariable Long orgId) {
        AdminMfaService.Challenge challenge = service.startChallenge(orgId);
        return new ChallengeResponse(challenge.token(), challenge.expiresAt());
    }

    @Operation(summary = "Grant short-lived support access", description = "Requires a 20-character reason, a fresh step-up MFA code and one or more allow-listed projections. The grant defaults to 15 minutes.")
    @PostMapping
    public AdminBreakGlassService.GrantView grant(@PathVariable Long orgId, @Valid @RequestBody GrantRequest request) {
        return service.grant(orgId, request == null ? null : request.reason(), request == null ? null : request.projections(), request == null ? null : request.mfaToken(), request == null ? null : request.mfaCode());
    }

    @GetMapping
    public AdminBreakGlassService.GrantView active(@PathVariable Long orgId) {
        return service.active(orgId);
    }

    @Operation(summary = "Read one audited support projection", description = "The projection is refused unless the authenticated admin has an active grant that explicitly names it. Every successful read writes a HIGH tenant audit row.")
    @GetMapping("/read/{projection}")
    public AdminBreakGlassService.ProjectionView read(@PathVariable Long orgId, @PathVariable String projection) {
        return service.read(orgId, projection);
    }

    @DeleteMapping
    public AdminBreakGlassService.GrantView revoke(@PathVariable Long orgId) {
        return service.revoke(orgId);
    }
}
