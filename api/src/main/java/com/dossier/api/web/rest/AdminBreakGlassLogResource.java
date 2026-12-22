package com.dossier.api.web.rest;

import com.dossier.api.security.AuthoritiesConstants;
import com.dossier.api.service.ent.AdminBreakGlassService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import tech.jhipster.web.util.PaginationUtil;

/** Platform Security page log for break-glass grants (Enterprise V2 X6.17). */
@RestController
@RequestMapping("/api/admin/security/break-glass")
@PreAuthorize("hasAuthority(\"" + AuthoritiesConstants.ADMIN + "\") and hasAuthority(\"" + AuthoritiesConstants.SUPPORT_ACCESS + "\")")
@Tag(name = "Admin break-glass log", description = "Filterable and exportable metadata for audited support grants.")
public class AdminBreakGlassLogResource {

    private final AdminBreakGlassService service;

    public AdminBreakGlassLogResource(AdminBreakGlassService service) {
        this.service = service;
    }

    @Operation(summary = "List break-glass grants", description = "Returns grant metadata only: admin, organization, reason, projections, expiry and status. Tenant content is never returned.")
    @GetMapping
    public ResponseEntity<List<AdminBreakGlassService.GrantLogView>> list(
        @RequestParam(name = "actor", required = false) String actor,
        @RequestParam(name = "orgId", required = false) Long orgId,
        @RequestParam(name = "status", required = false) String status,
        @RequestParam(name = "from", required = false) Instant from,
        @RequestParam(name = "to", required = false) Instant to,
        @RequestParam(name = "page", required = false) Integer page,
        @RequestParam(name = "size", required = false) Integer size
    ) {
        Page<AdminBreakGlassService.GrantLogView> result = service.listLog(actor, orgId, status, from, to, page, size);
        HttpHeaders headers = PaginationUtil.generatePaginationHttpHeaders(ServletUriComponentsBuilder.fromCurrentRequest(), result);
        return new ResponseEntity<>(result.getContent(), headers, HttpStatus.OK);
    }

    @Operation(summary = "Export break-glass grants", description = "Downloads the filtered grant metadata as a spreadsheet-safe CSV. The export writes an EXPORT admin-audit event.")
    @GetMapping(value = "/export", produces = "text/csv;charset=UTF-8")
    public ResponseEntity<byte[]> export(
        @RequestParam(name = "actor", required = false) String actor,
        @RequestParam(name = "orgId", required = false) Long orgId,
        @RequestParam(name = "status", required = false) String status,
        @RequestParam(name = "from", required = false) Instant from,
        @RequestParam(name = "to", required = false) Instant to
    ) {
        String csv = service.exportLog(actor, orgId, status, from, to);
        return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"break-glass-grants.csv\"")
            .cacheControl(CacheControl.noStore())
            .body(csv.getBytes(StandardCharsets.UTF_8));
    }
}
