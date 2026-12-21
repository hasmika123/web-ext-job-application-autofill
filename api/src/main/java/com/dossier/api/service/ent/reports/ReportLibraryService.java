package com.dossier.api.service.ent.reports;

import com.dossier.api.domain.ent.ops.ReportDefinition;
import com.dossier.api.domain.ent.ops.ReportMetric;
import com.dossier.api.domain.ent.ops.ReportRecipient;
import com.dossier.api.domain.ent.ops.ReportRun;
import com.dossier.api.domain.ent.ops.ReportExport;
import com.dossier.api.domain.enumeration.OrgMemberStatus;
import com.dossier.api.domain.enumeration.OrgRole;
import com.dossier.api.domain.enumeration.OrgStatus;
import com.dossier.api.domain.enumeration.NotificationKind;
import com.dossier.api.domain.enumeration.PermissionScope;
import com.dossier.api.repository.ent.ops.ReportDefinitionRepository;
import com.dossier.api.repository.ent.ops.ReportMetricRepository;
import com.dossier.api.repository.ent.ops.ReportRecipientRepository;
import com.dossier.api.repository.ent.ops.ReportRunRepository;
import com.dossier.api.repository.ent.ops.ReportExportRepository;
import com.dossier.api.repository.org.OrgMemberRepository;
import com.dossier.api.service.dto.ent.ReportLibraryDTO;
import com.dossier.api.service.dto.ent.ReportsDTO;
import com.dossier.api.service.dto.ent.ReportLibraryDTO.Definition;
import com.dossier.api.service.dto.ent.ReportLibraryDTO.Run;
import com.dossier.api.service.dto.ent.ReportLibraryDTO.RunPage;
import com.dossier.api.service.dto.ent.ReportLibraryDTO.RunResult;
import com.dossier.api.service.dto.ent.ReportLibraryDTO.SaveRequest;
import com.dossier.api.service.dto.ent.ReportLibraryDTO.Schedule;
import com.dossier.api.service.dto.ent.ReportLibraryDTO.Source;
import com.dossier.api.service.org.OrgAuditService;
import com.dossier.api.service.org.OrgException;
import com.dossier.api.service.org.OrgMembership;
import com.dossier.api.service.org.OrgNotFoundException;
import com.dossier.api.service.NotificationService;
import com.dossier.api.service.storage.FileStorage;
import com.dossier.api.service.storage.OrgStorageKeys;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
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

/** Tenant-scoped saved reports. The first real source is the existing admin pipeline overview; unsupported deferred families stay visible as metadata only. */
@Service
public class ReportLibraryService {

    public static final String VIEW = "reports.view";
    public static final String MANAGE = "reports.export";
    public static final String PIPELINE_SOURCE = "pipeline_overview";

    private final ReportDefinitionRepository definitions;
    private final ReportMetricRepository metrics;
    private final ReportRecipientRepository recipients;
    private final ReportRunRepository runs;
    private final ReportExportRepository exports;
    private final OrgMemberRepository members;
    private final ReportSourceRegistry sources;
    private final OrgReportsService reports;
    private final OrgAuditService audit;
    private final ObjectMapper json;
    private final FileStorage storage;
    private final Clock clock;
    private NotificationService notifications;

    @Autowired
    public ReportLibraryService(
        ReportDefinitionRepository definitions,
        ReportMetricRepository metrics,
        ReportRecipientRepository recipients,
        ReportRunRepository runs,
        ReportExportRepository exports,
        OrgMemberRepository members,
        ReportSourceRegistry sources,
        OrgReportsService reports,
        OrgAuditService audit,
        ObjectMapper json,
        FileStorage storage
    ) {
        this(definitions, metrics, recipients, runs, exports, members, sources, reports, audit, json, storage, Clock.systemUTC());
    }

    ReportLibraryService(
        ReportDefinitionRepository definitions,
        ReportMetricRepository metrics,
        ReportRecipientRepository recipients,
        ReportRunRepository runs,
        ReportExportRepository exports,
        OrgMemberRepository members,
        ReportSourceRegistry sources,
        OrgReportsService reports,
        OrgAuditService audit,
        ObjectMapper json,
        FileStorage storage,
        Clock clock
    ) {
        this.definitions = definitions;
        this.metrics = metrics;
        this.recipients = recipients;
        this.members = members;
        this.sources = sources;
        this.reports = reports;
        this.audit = audit;
        this.json = json;
        this.storage = storage;
        this.clock = clock;
        this.runs = runs;
        this.exports = exports;
    }

    @Autowired(required = false)
    void setNotifications(NotificationService notifications) { this.notifications = notifications; }

    public void requireView(OrgMembership me) {
        if (me == null || me.scopeFor(VIEW).filter(scope -> scope == PermissionScope.ORG).isEmpty()) throw new OrgNotFoundException();
    }

    public void requireManage(OrgMembership me) {
        if (me == null || me.scopeFor(MANAGE).filter(scope -> scope == PermissionScope.ORG).isEmpty()) throw new OrgNotFoundException();
    }

    @Transactional(readOnly = true)
    public ReportLibraryDTO.Page list(OrgMembership me, String family, String type, Long ownerId, String frequency, String q, Integer page, Integer size) {
        requireView(me);
        int p = page == null ? 0 : Math.max(0, page);
        int n = size == null ? 25 : Math.min(100, Math.max(1, size));
        String normalizedFamily = blankToNull(family);
        String normalizedType = blankToNull(type);
        String normalizedFrequency = blankToNull(frequency);
        String normalizedQuery = q == null ? "" : q.strip().toLowerCase(Locale.ROOT);
        var result = definitions.search(me.orgId(), normalizedFamily, normalizedType, ownerId, normalizedFrequency, normalizedQuery, PageRequest.of(p, n, Sort.by(Sort.Direction.DESC, "lastRunAt").and(Sort.by(Sort.Direction.ASC, "id"))));
        return new ReportLibraryDTO.Page(result.getContent().stream().map(d -> toDefinition(me.orgId(), d)).toList(), result.getNumber(), result.getSize(), result.getTotalElements(), result.hasNext());
    }

    @Transactional(readOnly = true)
    public List<Source> sources(String family, OrgMembership me) {
        requireView(me);
        return sources.forFamily(family).stream().map(s -> new Source(s.key(), s.family(), s.reportType(), s.label(), s.metrics(), s.available())).toList();
    }

    @Transactional(readOnly = true)
    public Definition get(OrgMembership me, Long id) {
        requireView(me);
        return definitions.findByOrgIdAndId(me.orgId(), id)
            .filter(row -> !"DELETED".equals(row.getStatus()))
            .map(row -> toDefinition(me.orgId(), row))
            .orElseThrow(OrgNotFoundException::new);
    }

    @Transactional
    public Definition create(OrgMembership me, SaveRequest request) {
        requireManage(me);
        Validated v = validate(request);
        Instant now = Instant.now(clock);
        ReportDefinition d = new ReportDefinition();
        d.setOrgId(me.orgId());
        d.setName(v.name());
        d.setDescription(trimTo(request.description(), 300));
        d.setFamily(v.source().family());
        d.setReportType(v.source().reportType());
        d.setSourceKey(v.source().key());
        d.setOwnerMemberId(me.memberId());
        d.setUpdatedByMemberId(me.memberId());
        d.setStatus(v.status());
        d.setParamsJson(toJson(request.params()));
        applySchedule(d, v.schedule(), now);
        d.setCreatedAt(now);
        d.setUpdatedAt(now);
        d = definitions.saveAndFlush(d);
        replaceMetrics(me.orgId(), d.getId(), v.metrics());
        replaceRecipients(me.orgId(), d.getId(), v.recipients());
        audit.record(me, OrgAuditService.REPORT_CREATE, OrgAuditService.TARGET_REPORT, null, String.valueOf(d.getId()), "source=" + d.getSourceKey());
        return toDefinition(me.orgId(), d);
    }

    @Transactional
    public Definition update(OrgMembership me, Long id, SaveRequest request) {
        requireManage(me);
        ReportDefinition d = definitions.findByOrgIdAndId(me.orgId(), id).filter(row -> !"DELETED".equals(row.getStatus())).orElseThrow(OrgNotFoundException::new);
        Validated v = validate(request);
        d.setName(v.name());
        d.setDescription(trimTo(request.description(), 300));
        d.setFamily(v.source().family());
        d.setReportType(v.source().reportType());
        d.setSourceKey(v.source().key());
        d.setUpdatedByMemberId(me.memberId());
        d.setStatus(v.status());
        d.setParamsJson(toJson(request.params()));
        applySchedule(d, v.schedule(), Instant.now(clock));
        d.setUpdatedAt(Instant.now(clock));
        definitions.saveAndFlush(d);
        replaceMetrics(me.orgId(), d.getId(), v.metrics());
        replaceRecipients(me.orgId(), d.getId(), v.recipients());
        audit.record(me, OrgAuditService.REPORT_UPDATE, OrgAuditService.TARGET_REPORT, null, String.valueOf(id), "source=" + d.getSourceKey());
        return toDefinition(me.orgId(), d);
    }

    @Transactional
    public void delete(OrgMembership me, Long id) {
        requireManage(me);
        ReportDefinition d = definitions.findByOrgIdAndId(me.orgId(), id).orElseThrow(OrgNotFoundException::new);
        d.setStatus("DELETED");
        d.setNextRunAt(null);
        d.setUpdatedByMemberId(me.memberId());
        d.setUpdatedAt(Instant.now(clock));
        definitions.save(d);
        audit.record(me, OrgAuditService.REPORT_DELETE, OrgAuditService.TARGET_REPORT, null, String.valueOf(id), null);
    }

    @Transactional
    public RunResult run(OrgMembership me, Long id) {
        requireView(me);
        if (runs.countByOrgIdAndTriggerKindAndStartedAtAfter(me.orgId(), "MANUAL", Instant.now(clock).minus(Duration.ofHours(1))) >= 20) {
            throw OrgException.coded(429, "REPORT_RUN_LIMIT", "This organization has reached its report run limit for the hour", Map.of("retryAfterSeconds", 3600));
        }
        ReportDefinition d = definitions.findByOrgIdAndId(me.orgId(), id).filter(row -> !"DELETED".equals(row.getStatus())).orElseThrow(OrgNotFoundException::new);
        return execute(d, me, "MANUAL", Instant.now(clock));
    }

    @Transactional(readOnly = true)
    public RunPage runs(OrgMembership me, Long definitionId, Integer page, Integer size) {
        requireView(me);
        definitions.findByOrgIdAndId(me.orgId(), definitionId).orElseThrow(OrgNotFoundException::new);
        int p = page == null ? 0 : Math.max(0, page);
        int n = size == null ? 25 : Math.min(100, Math.max(1, size));
        var result = runs.findByOrgIdAndDefinitionIdOrderByStartedAtDesc(me.orgId(), definitionId, PageRequest.of(p, n));
        return new RunPage(result.getContent().stream().map(this::toRun).toList(), result.getNumber(), result.getSize(), result.getTotalElements(), result.hasNext());
    }

    @Transactional
    public ReportLibraryDTO.Export export(OrgMembership me, Long definitionId) {
        requireManage(me);
        ReportDefinition definition = definitions.findByOrgIdAndId(me.orgId(), definitionId)
            .filter(row -> !"DELETED".equals(row.getStatus()))
            .orElseThrow(OrgNotFoundException::new);
        RunResult result = execute(definition, me, "MANUAL", Instant.now(clock));
        if (result.overview() == null) throw OrgException.coded(422, "REPORT_EXPORT_FAILED", "The report did not produce an export", Map.of());
        String csv = OrgReportsExportService.toCsv(result.overview());
        byte[] bytes = csv.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        Instant now = Instant.now(clock);
        ReportExport export = new ReportExport();
        export.setOrgId(me.orgId());
        export.setDefinitionId(definitionId);
        export.setRunId(result.run().id());
        export.setFormat("CSV");
        export.setStatus("READY");
        export.setRequestedByMemberId(me.memberId());
        export.setRequestedAt(now);
        export.setFileName(safeFileName(definition.getName()) + ".csv");
        export.setSizeKb((bytes.length + 1023) / 1024);
        export.setRowCount(Math.max(0, (int) csv.lines().count() - 1));
        export.setExpiresAt(now.plus(Duration.ofHours(24)));
        export = exports.saveAndFlush(export);
        export.setFileKey(OrgStorageKeys.reportExportKey(me.orgId(), export.getId(), "csv"));
        storage.store(export.getFileKey(), bytes, "text/csv;charset=UTF-8");
        exports.save(export);
        audit.record(me, OrgAuditService.EXPORT, OrgAuditService.TARGET_REPORT, null, String.valueOf(definitionId), "saved report CSV");
        return toExport(export);
    }

    @Transactional(readOnly = true)
    public ReportLibraryDTO.ExportPage exports(OrgMembership me, Integer page, Integer size) {
        requireManage(me);
        int p = page == null ? 0 : Math.max(0, page);
        int n = size == null ? 25 : Math.min(100, Math.max(1, size));
        var result = exports.findByOrgIdOrderByRequestedAtDesc(me.orgId(), PageRequest.of(p, n));
        return new ReportLibraryDTO.ExportPage(result.getContent().stream().map(this::toExport).toList(), result.getNumber(), result.getSize(), result.getTotalElements(), result.hasNext());
    }

    @Transactional(readOnly = true)
    public Download download(OrgMembership me, Long exportId) {
        requireManage(me);
        ReportExport export = exports.findByOrgIdAndId(me.orgId(), exportId).orElseThrow(OrgNotFoundException::new);
        if (export.getExpiresAt() != null && !export.getExpiresAt().isAfter(Instant.now(clock))) throw OrgException.coded(410, "REPORT_EXPORT_EXPIRED", "That export has expired", Map.of());
        if (!"READY".equals(export.getStatus()) || export.getFileKey() == null) throw new OrgNotFoundException();
        FileStorage.StoredFile file = storage.load(export.getFileKey());
        return new Download(export.getFileName(), file.contentType(), file.content());
    }

    public record Download(String fileName, String contentType, byte[] bytes) {}

    /** Called by the hourly job after the cross-instance lease is acquired. */
    @Transactional
    public RunPass runDue(Long orgId, Instant now) {
        int completed = 0;
        int failed = 0;
        for (ReportDefinition d : definitions.findDueByOrgId(orgId, now)) {
            try {
                if (!sources.find(d.getSourceKey()).filter(ReportSourceRegistry.Source::available).isPresent()) {
                    markUnsupported(d, now);
                    failed++;
                } else {
                    RunResult result = execute(d, system(d.getOrgId()), "SCHEDULED", now);
                    if ("FAILED".equals(result.run().status())) failed++; else completed++;
                }
            } catch (RuntimeException e) {
                markFailed(d, now, e.getMessage() == null ? "Report execution failed" : e.getMessage());
                failed++;
            }
        }
        return new RunPass(completed, failed);
    }

    public record RunPass(int completed, int failed) {
        public int total() { return completed + failed; }
    }

    private RunResult execute(ReportDefinition d, OrgMembership actor, String trigger, Instant now) {
        ReportSourceRegistry.Source source = sources.find(d.getSourceKey()).filter(ReportSourceRegistry.Source::available).orElseThrow(() -> OrgException.coded(422, "REPORT_SOURCE_UNAVAILABLE", "That report source is not available yet", Map.of("sourceKey", d.getSourceKey())));
        String range = paramsRange(d.getParamsJson());
        Instant started = now;
        ReportRun run = new ReportRun();
        run.setOrgId(d.getOrgId());
        run.setDefinitionId(d.getId());
        run.setTriggerKind(trigger);
        run.setRunByMemberId("MANUAL".equals(trigger) ? actor.memberId() : null);
        run.setStartedAt(started);
        try {
            ReportsDTO.Overview overview = reports.overview(actor, range);
            run.setStatus("COMPLETED");
            run.setFinishedAt(Instant.now(clock));
            run.setChartsCount(6);
            run.setTablesCount(4);
            run.setSummary(source.label() + " generated for the last " + overview.rangeDays() + " days");
            d.setLastRunAt(started);
            d.setLastRunStatus(run.getStatus());
            d.setLastRunSummary(run.getSummary());
            if ("SCHEDULED".equals(trigger)) d.setNextRunAt(ReportScheduleCalculator.nextRun(d.getScheduleFrequency(), d.getScheduleDay(), d.getScheduleTime(), now));
            d.setUpdatedAt(Instant.now(clock));
            runs.save(run);
            definitions.save(d);
            if ("SCHEDULED".equals(trigger)) notifyRecipients(d, run);
            if ("MANUAL".equals(trigger)) audit.record(actor, OrgAuditService.REPORT_RUN, OrgAuditService.TARGET_REPORT, null, String.valueOf(d.getId()), "trigger=MANUAL");
            return new RunResult(toRun(run), overview);
        } catch (RuntimeException e) {
            run.setStatus("FAILED");
            run.setFinishedAt(Instant.now(clock));
            run.setErrorLabel(trimTo(e.getMessage(), 160));
            run.setSummary("Report run failed");
            d.setLastRunAt(started);
            d.setLastRunStatus(run.getStatus());
            d.setLastRunSummary(run.getSummary());
            if ("SCHEDULED".equals(trigger)) d.setNextRunAt(ReportScheduleCalculator.nextRun(d.getScheduleFrequency(), d.getScheduleDay(), d.getScheduleTime(), now));
            runs.save(run);
            definitions.save(d);
            if ("MANUAL".equals(trigger)) throw e;
            return new RunResult(toRun(run), null);
        }
    }

    private void markUnsupported(ReportDefinition d, Instant now) {
        ReportRun run = new ReportRun();
        run.setOrgId(d.getOrgId());
        run.setDefinitionId(d.getId());
        run.setTriggerKind("SCHEDULED");
        run.setStartedAt(now);
        run.setFinishedAt(now);
        run.setStatus("FAILED");
        run.setSummary("Report source is not available yet");
        run.setErrorLabel("REPORT_SOURCE_UNAVAILABLE");
        runs.save(run);
        d.setLastRunAt(now);
        d.setLastRunStatus("FAILED");
        d.setLastRunSummary(run.getSummary());
        d.setNextRunAt(ReportScheduleCalculator.nextRun(d.getScheduleFrequency(), d.getScheduleDay(), d.getScheduleTime(), now));
        d.setUpdatedAt(now);
        definitions.save(d);
    }

    private void markFailed(ReportDefinition d, Instant now, String message) {
        d.setLastRunAt(now);
        d.setLastRunStatus("FAILED");
        d.setLastRunSummary(trimTo(message, 200));
        d.setNextRunAt(ReportScheduleCalculator.nextRun(d.getScheduleFrequency(), d.getScheduleDay(), d.getScheduleTime(), now));
        d.setUpdatedAt(now);
        definitions.save(d);
    }

    private void notifyRecipients(ReportDefinition definition, ReportRun run) {
        if (notifications == null) return;
        String dedupe = "report-run:" + definition.getId() + ":" + run.getStartedAt();
        String link = "/w/admin/reports?report=" + definition.getId();
        List<Long> recipientIds = recipients.findByOrgIdAndDefinitionId(definition.getOrgId(), definition.getId()).stream().map(ReportRecipient::getMemberId).toList();
        if (recipientIds.isEmpty()) return;
        for (var member : members.findByOrgIdAndIdIn(definition.getOrgId(), recipientIds)) {
            if (member.getUserId() == null) continue;
            notifications.publish(NotificationKind.SYSTEM, member.getUserId(), new NotificationService.Payload(
                definition.getName() + " is ready",
                run.getSummary() == null ? "Your scheduled report completed." : run.getSummary(),
                link,
                null,
                "report:" + definition.getId(),
                dedupe + ":" + member.getId(),
                null,
                false,
                null
            ));
        }
    }

    private Definition toDefinition(Long orgId, ReportDefinition d) {
        return new Definition(
            d.getId(), d.getName(), d.getDescription(), d.getFamily(), d.getReportType(), d.getSourceKey(), d.getOwnerMemberId(), d.getStatus(),
            new Schedule(d.getScheduleFrequency(), d.getScheduleDay(), d.getScheduleTime()), d.getLastRunAt(), d.getLastRunStatus(), d.getLastRunSummary(), d.getNextRunAt(),
            metrics.findByOrgIdAndDefinitionIdOrderBySortOrderAsc(orgId, d.getId()).stream().map(ReportMetric::getLabel).toList(),
            recipients.findByOrgIdAndDefinitionId(orgId, d.getId()).stream().map(ReportRecipient::getMemberId).toList(), parseJson(d.getParamsJson())
        );
    }

    private Run toRun(ReportRun r) {
        return new Run(r.getId(), r.getDefinitionId(), r.getStatus(), r.getTriggerKind(), r.getRunByMemberId(), r.getStartedAt(), r.getFinishedAt(), r.getChartsCount(), r.getTablesCount(), r.getSummary(), r.getErrorLabel());
    }

    private ReportLibraryDTO.Export toExport(ReportExport e) {
        return new ReportLibraryDTO.Export(e.getId(), e.getDefinitionId(), e.getRunId(), e.getFormat(), e.getStatus(), e.getFileName(), e.getSizeKb(), e.getRowCount(), e.getRequestedAt(), e.getExpiresAt());
    }

    private static String safeFileName(String name) {
        String value = name == null ? "report" : name.strip().replaceAll("[^A-Za-z0-9._-]+", "-");
        return value.isBlank() ? "report" : value.substring(0, Math.min(100, value.length()));
    }

    private Validated validate(SaveRequest request) {
        if (request == null) throw OrgException.coded(422, "REPORT_BODY_INVALID", "A report definition is required", Map.of());
        String name = request.name() == null ? "" : request.name().strip();
        if (name.isEmpty() || name.length() > 120) throw OrgException.coded(422, "REPORT_NAME_INVALID", "Report name must be between 1 and 120 characters", Map.of());
        ReportSourceRegistry.Source source = sources.find(request.sourceKey()).orElseThrow(() -> OrgException.coded(422, "REPORT_SOURCE_INVALID", "Choose a built-in report source", Map.of()));
        if (!source.available()) throw OrgException.coded(422, "REPORT_SOURCE_UNAVAILABLE", "That report source is not available yet", Map.of("sourceKey", source.key()));
        String status = request.status() == null || request.status().isBlank() ? "ACTIVE" : request.status().strip().toUpperCase(Locale.ROOT);
        if (!Set.of("ACTIVE", "PAUSED").contains(status)) throw OrgException.coded(422, "REPORT_STATUS_INVALID", "Status must be ACTIVE or PAUSED", Map.of());
        Schedule schedule = request.schedule() == null ? new Schedule("NONE", null, null) : new Schedule(normalizeFrequency(request.schedule().frequency()), request.schedule().day(), request.schedule().time());
        validateSchedule(schedule);
        List<String> chosenMetrics = request.metrics() == null || request.metrics().isEmpty() ? source.metrics() : List.copyOf(request.metrics());
        if (!source.metrics().containsAll(chosenMetrics)) throw OrgException.coded(422, "REPORT_METRICS_INVALID", "A report metric is not part of the selected source", Map.of());
        List<Long> chosenRecipients = request.recipients() == null ? List.of() : request.recipients().stream().filter(java.util.Objects::nonNull).distinct().toList();
        return new Validated(name, source, schedule, status, chosenMetrics, chosenRecipients);
    }

    private void validateSchedule(Schedule schedule) {
        try {
            ReportScheduleCalculator.nextRun(schedule.frequency(), schedule.day(), schedule.time(), Instant.now(clock));
        } catch (IllegalArgumentException e) {
            throw OrgException.coded(422, "REPORT_SCHEDULE_INVALID", e.getMessage(), Map.of());
        }
    }

    private void applySchedule(ReportDefinition d, Schedule schedule, Instant now) {
        d.setScheduleFrequency(schedule.frequency());
        d.setScheduleDay(schedule.day());
        d.setScheduleTime(schedule.time());
        d.setNextRunAt(ReportScheduleCalculator.nextRun(schedule.frequency(), schedule.day(), schedule.time(), now));
    }

    private void replaceMetrics(Long orgId, Long definitionId, List<String> labels) {
        metrics.deleteByOrgIdAndDefinitionId(orgId, definitionId);
        List<ReportMetric> rows = new ArrayList<>();
        for (int i = 0; i < labels.size(); i++) {
            ReportMetric row = new ReportMetric();
            row.setOrgId(orgId);
            row.setDefinitionId(definitionId);
            row.setLabel(labels.get(i));
            row.setSortOrder(i);
            rows.add(row);
        }
        metrics.saveAll(rows);
    }

    private void replaceRecipients(Long orgId, Long definitionId, List<Long> ids) {
        recipients.deleteByOrgIdAndDefinitionId(orgId, definitionId);
        if (ids.isEmpty()) return;
        Set<Long> found = members.findByOrgIdAndIdIn(orgId, ids).stream().filter(m -> m.getStatus() == OrgMemberStatus.ACTIVE).map(m -> m.getId()).collect(Collectors.toSet());
        if (found.size() != new HashSet<>(ids).size()) throw OrgException.coded(422, "REPORT_RECIPIENT_INVALID", "Recipients must be active members of this organization", Map.of());
        recipients.saveAll(ids.stream().map(id -> {
            ReportRecipient row = new ReportRecipient();
            row.setOrgId(orgId);
            row.setDefinitionId(definitionId);
            row.setMemberId(id);
            row.setCreatedAt(Instant.now(clock));
            return row;
        }).toList());
    }

    private OrgMembership system(Long orgId) {
        return new OrgMembership(orgId, null, null, OrgAuditService.SYSTEM_ACTOR, OrgRole.ADMIN, OrgMemberStatus.ACTIVE, OrgStatus.ACTIVE, List.of(), Map.of(VIEW, PermissionScope.ORG));
    }

    private String paramsRange(String raw) {
        JsonNode node = parseJson(raw);
        if (node == null || !node.has("range")) return null;
        return node.path("range").asText(null);
    }

    private String toJson(JsonNode node) {
        if (node == null || node.isNull()) return null;
        try {
            return json.writeValueAsString(node);
        } catch (JsonProcessingException e) {
            throw OrgException.coded(422, "REPORT_PARAMS_INVALID", "Report parameters are not valid JSON", Map.of());
        }
    }

    private JsonNode parseJson(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return json.readTree(raw);
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    private static String normalizeFrequency(String raw) {
        return raw == null || raw.isBlank() ? "NONE" : raw.strip().toUpperCase(Locale.ROOT);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip().toUpperCase(Locale.ROOT);
    }

    private static String trimTo(String value, int max) {
        if (value == null) return null;
        String trimmed = value.strip();
        return trimmed.length() <= max ? trimmed : trimmed.substring(0, max);
    }

    private record Validated(String name, ReportSourceRegistry.Source source, Schedule schedule, String status, List<String> metrics, List<Long> recipients) {}
}
