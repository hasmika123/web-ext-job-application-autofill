package com.dossier.api.web.rest.ent;

import com.dossier.api.service.dto.ent.ReportLibraryDTO;
import com.dossier.api.service.dto.ent.ReportLibraryDTO.Definition;
import com.dossier.api.service.dto.ent.ReportLibraryDTO.RunPage;
import com.dossier.api.service.dto.ent.ReportLibraryDTO.RunResult;
import com.dossier.api.service.dto.ent.ReportLibraryDTO.SaveRequest;
import com.dossier.api.service.dto.ent.ReportLibraryDTO.Source;
import com.dossier.api.service.ent.reports.ReportLibraryService;
import com.dossier.api.service.org.OrgMembership;
import com.dossier.api.web.rest.org.OrgPermissionRequired;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/** Saved report definitions and run history. The service applies the reports.view/reports.export org-scope gates. */
@RestController("entOrgReportsLibraryResource")
@RequestMapping("/api/orgs/{orgId}/reports/library")
@Tag(name = "org-report-library", description = "Saved report definitions, schedules and run history.")
public class OrgReportsLibraryResource {

    private final ReportLibraryService service;

    public OrgReportsLibraryResource(ReportLibraryService service) {
        this.service = service;
    }

    @GetMapping
    @OrgPermissionRequired
    @Operation(summary = "List saved reports")
    public ReportLibraryDTO.Page list(
        @RequestAttribute(OrgPermissionRequired.MEMBERSHIP_ATTRIBUTE) OrgMembership me,
        @RequestParam(required = false) String family,
        @RequestParam(name = "type", required = false) String type,
        @RequestParam(required = false) Long ownerId,
        @RequestParam(required = false) String frequency,
        @RequestParam(required = false) String q,
        @RequestParam(defaultValue = "0") Integer page,
        @RequestParam(defaultValue = "25") Integer size
    ) {
        return service.list(me, family, type, ownerId, frequency, q, page, size);
    }

    @GetMapping("/sources")
    @OrgPermissionRequired
    @Operation(summary = "List report sources")
    public List<Source> sources(
        @RequestAttribute(OrgPermissionRequired.MEMBERSHIP_ATTRIBUTE) OrgMembership me,
        @RequestParam(required = false) String family
    ) {
        return service.sources(family, me);
    }

    @GetMapping("/{id}")
    @OrgPermissionRequired
    public Definition get(@RequestAttribute(OrgPermissionRequired.MEMBERSHIP_ATTRIBUTE) OrgMembership me, @PathVariable Long id) {
        return service.get(me, id);
    }

    @PostMapping
    @OrgPermissionRequired
    @Operation(summary = "Create a saved report")
    public Definition create(@RequestAttribute(OrgPermissionRequired.MEMBERSHIP_ATTRIBUTE) OrgMembership me, @RequestBody SaveRequest request) {
        return service.create(me, request);
    }

    @PatchMapping("/{id}")
    @OrgPermissionRequired
    @Operation(summary = "Update a saved report")
    public Definition update(@RequestAttribute(OrgPermissionRequired.MEMBERSHIP_ATTRIBUTE) OrgMembership me, @PathVariable Long id, @RequestBody SaveRequest request) {
        return service.update(me, id, request);
    }

    @DeleteMapping("/{id}")
    @OrgPermissionRequired
    @Operation(summary = "Delete a saved report")
    public void delete(@RequestAttribute(OrgPermissionRequired.MEMBERSHIP_ATTRIBUTE) OrgMembership me, @PathVariable Long id) {
        service.delete(me, id);
    }

    @PostMapping("/{id}/run")
    @OrgPermissionRequired
    @Operation(summary = "Run a saved report now")
    public RunResult run(@RequestAttribute(OrgPermissionRequired.MEMBERSHIP_ATTRIBUTE) OrgMembership me, @PathVariable Long id) {
        return service.run(me, id);
    }

    @GetMapping("/{id}/runs")
    @OrgPermissionRequired
    @Operation(summary = "List saved report runs")
    public RunPage runs(
        @RequestAttribute(OrgPermissionRequired.MEMBERSHIP_ATTRIBUTE) OrgMembership me,
        @PathVariable Long id,
        @RequestParam(defaultValue = "0") Integer page,
        @RequestParam(defaultValue = "25") Integer size
    ) {
        return service.runs(me, id, page, size);
    }

    @PostMapping("/{id}/export")
    @OrgPermissionRequired
    @Operation(summary = "Export a saved report as CSV")
    public ReportLibraryDTO.Export export(@RequestAttribute(OrgPermissionRequired.MEMBERSHIP_ATTRIBUTE) OrgMembership me, @PathVariable Long id) {
        return service.export(me, id);
    }

    @GetMapping("/exports")
    @OrgPermissionRequired
    public ReportLibraryDTO.ExportPage exports(
        @RequestAttribute(OrgPermissionRequired.MEMBERSHIP_ATTRIBUTE) OrgMembership me,
        @RequestParam(defaultValue = "0") Integer page,
        @RequestParam(defaultValue = "25") Integer size
    ) { return service.exports(me, page, size); }

    @GetMapping("/exports/{id}/download")
    @OrgPermissionRequired
    public ResponseEntity<byte[]> download(@RequestAttribute(OrgPermissionRequired.MEMBERSHIP_ATTRIBUTE) OrgMembership me, @PathVariable Long id) {
        ReportLibraryService.Download file = service.download(me, id);
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + file.fileName().replace("\"", "") + "\"")
            .cacheControl(CacheControl.noStore())
            .contentType(MediaType.parseMediaType(file.contentType() == null ? "text/csv;charset=UTF-8" : file.contentType()))
            .body(file.bytes());
    }
}
