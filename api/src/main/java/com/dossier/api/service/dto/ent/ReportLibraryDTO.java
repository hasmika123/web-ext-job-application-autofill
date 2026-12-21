package com.dossier.api.service.dto.ent;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.List;

/** Wire contracts for the saved Reports Library. Rows contain metadata only; a run returns the existing report overview separately. */
public final class ReportLibraryDTO {

    private ReportLibraryDTO() {}

    public record Schedule(String frequency, Integer day, String time) {}

    public record Source(String key, String family, String reportType, String label, List<String> metrics, boolean available) {}

    public record Definition(
        Long id,
        String name,
        String description,
        String family,
        String reportType,
        String sourceKey,
        Long ownerMemberId,
        String status,
        Schedule schedule,
        Instant lastRunAt,
        String lastRunStatus,
        String lastRunSummary,
        Instant nextRunAt,
        List<String> metrics,
        List<Long> recipients,
        JsonNode params
    ) {}

    public record Page(List<Definition> items, int page, int size, long total, boolean hasNext) {}

    public record SaveRequest(
        String name,
        String description,
        String sourceKey,
        String family,
        JsonNode params,
        List<String> metrics,
        List<Long> recipients,
        Schedule schedule,
        String status
    ) {}

    public record Run(
        Long id,
        Long definitionId,
        String status,
        String triggerKind,
        Long runByMemberId,
        Instant startedAt,
        Instant finishedAt,
        Integer chartsCount,
        Integer tablesCount,
        String summary,
        String errorLabel
    ) {}

    public record RunPage(List<Run> items, int page, int size, long total, boolean hasNext) {}

    public record RunResult(Run run, ReportsDTO.Overview overview) {}

    public record Export(Long id, Long definitionId, Long runId, String format, String status, String fileName, Integer sizeKb, Integer rowCount, Instant requestedAt, Instant expiresAt) {}

    public record ExportPage(List<Export> items, int page, int size, long total, boolean hasNext) {}
}
