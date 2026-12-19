package com.dossier.api.repository;

import com.dossier.api.domain.ResumeDoc;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/** Resume Builder documents (R0.1). Keyed by resume id; always read with the owning user's id. */
@Repository
public interface ResumeDocRepository extends JpaRepository<ResumeDoc, Long> {
    Optional<ResumeDoc> findByResumeIdAndUserId(Long resumeId, Long userId);

    List<ResumeDoc> findByUserId(Long userId);

    /** The content hash of a document, without loading it (the consultant's approve compares it with the version they reviewed). */
    @Query("select d.contentHash from ResumeDoc d where d.resumeId = :resumeId")
    Optional<String> findContentHashByResumeId(@Param("resumeId") Long resumeId);

    /**
     * Just the list-view columns per document (template + export state + PDF job state) - the list
     * views must not load every doc_json. {@code themeJson} (a few hundred bytes, 8 KB at most) is what
     * the render hash needs to tell a stale PDF from a current one.
     */
    @Query(
        "select d.resumeId as resumeId, d.templateId as templateId, d.contentHash as contentHash, " +
        "d.exportedHash as exportedHash, d.exportedAt as exportedAt, d.themeJson as themeJson, d.score as score, " +
        "d.pdfStatus as pdfStatus, d.pdfAttempts as pdfAttempts, d.pdfError as pdfError, d.pdfPages as pdfPages, d.thumbHash as thumbHash " +
        "from ResumeDoc d where d.user.id = :userId"
    )
    List<BuiltMetaRow> findBuiltMetaByUserId(@Param("userId") Long userId);

    interface BuiltMetaRow {
        Long getResumeId();

        String getTemplateId();

        String getContentHash();

        String getExportedHash();

        java.time.Instant getExportedAt();

        String getThemeJson();

        Integer getScore();

        String getPdfStatus();

        int getPdfAttempts();

        String getPdfError();

        Integer getPdfPages();

        /** The render hash the card thumbnail was made from (null = none yet, R3.13). */
        String getThumbHash();
    }

    /** What the PDF pipeline needs of a row to judge it, without loading {@code doc_json}. */
    @Query(
        "select d.resumeId as resumeId, d.user.id as userId, d.templateId as templateId, d.contentHash as contentHash, " +
        "d.themeJson as themeJson, d.docVersion as docVersion, d.exportedHash as exportedHash, d.exportedAt as exportedAt, " +
        "d.pdfStatus as pdfStatus, d.pdfAttempts as pdfAttempts, d.pdfError as pdfError, d.pdfWorker as pdfWorker, " +
        "d.pdfRequestedAt as pdfRequestedAt, d.resume.label as label, d.resume.r2ObjectKey as r2ObjectKey, d.thumbKey as thumbKey from ResumeDoc d where d.resumeId in :ids"
    )
    List<PdfJobRow> findPdfJobRows(@Param("ids") Collection<Long> ids);

    interface PdfJobRow {
        Long getResumeId();

        Long getUserId();

        String getTemplateId();

        String getContentHash();

        String getThemeJson();

        int getDocVersion();

        String getExportedHash();

        Instant getExportedAt();

        String getPdfStatus();

        int getPdfAttempts();

        String getPdfError();

        String getPdfWorker();

        Instant getPdfRequestedAt();

        String getLabel();

        String getR2ObjectKey();

        /** Storage key of the card thumbnail (R3.13), null when there is none. */
        String getThumbKey();
    }

    /**
     * Records the card thumbnail's storage key and the render hash it shows (R3.13). A bulk update like every other
     * write of the job pipeline: the document's optimistic-lock version must not move.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update ResumeDoc d set d.thumbKey = :key, d.thumbHash = :hash where d.resumeId = :resumeId")
    int setThumb(@Param("resumeId") Long resumeId, @Param("key") String key, @Param("hash") String hash);

    /**
     * Stamp an export without touching {@code @Version}: a bulk update does not bump it, which is the
     * point (an export must not make an open editor's {@code If-Match} stale). Callers check ownership first.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update ResumeDoc d set d.exportedAt = :at, d.exportedHash = :hash, d.pdfPages = null where d.resumeId = :resumeId")
    int recordExport(@Param("resumeId") Long resumeId, @Param("hash") String hash, @Param("at") java.time.Instant at);

    /** Records the synchronous export and the measured page count without moving the editor's version. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
        "update ResumeDoc d set d.exportedAt = :at, d.exportedHash = :hash, d.pdfPages = :pages where d.resumeId = :resumeId"
    )
    int recordExportWithPages(
        @Param("resumeId") Long resumeId,
        @Param("hash") String hash,
        @Param("pages") Integer pages,
        @Param("at") java.time.Instant at
    );

    /**
     * Atomically records a synchronous export that changed only the automatic fit rung. The source
     * content/template/theme predicates prevent a late Chromium result from overwriting a newer edit;
     * the bulk update deliberately leaves {@code doc_version} alone.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
        // Native: theme_json is a MySQL JSON column, and MySQL never finds a JSON value equal to a plain string parameter, so the JPQL
        // "d.themeJson = :sourceTheme" matched no row and every fit export answered 409. CAST(... AS JSON) compares the two as JSON.
        value = "update resume_doc set theme_json = CAST(:theme AS JSON), exported_at = :at, exported_hash = :hash, " +
         "pdf_status = 'READY', pdf_attempts = 0, pdf_error = null, pdf_lease_until = null, pdf_worker = null, pdf_pages = null " +
        "where resume_id = :resumeId and content_hash = :contentHash and template_id = :templateId and theme_json = CAST(:sourceTheme AS JSON)",
        nativeQuery = true
    )
    int recordExportWithFit(
        @Param("resumeId") Long resumeId,
        @Param("contentHash") String contentHash,
        @Param("templateId") String templateId,
        @Param("sourceTheme") String sourceTheme,
        @Param("theme") String theme,
        @Param("hash") String hash,
        @Param("at") java.time.Instant at
    );

    /** Fit-aware export recording with the exact page count returned by Chromium. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
        value = "update resume_doc set theme_json = CAST(:theme AS JSON), exported_at = :at, exported_hash = :hash, pdf_pages = :pages, " +
        "pdf_status = 'READY', pdf_attempts = 0, pdf_error = null, pdf_lease_until = null, pdf_worker = null " +
        "where resume_id = :resumeId and content_hash = :contentHash and template_id = :templateId and theme_json = CAST(:sourceTheme AS JSON)",
        nativeQuery = true
    )
    int recordExportWithFitAndPages(
        @Param("resumeId") Long resumeId,
        @Param("contentHash") String contentHash,
        @Param("templateId") String templateId,
        @Param("sourceTheme") String sourceTheme,
        @Param("theme") String theme,
        @Param("hash") String hash,
        @Param("pages") Integer pages,
        @Param("at") java.time.Instant at
    );

    /** The documents derived from a master (tailored copies and the like), by the master's resume id. */
    List<ResumeDoc> findByUserIdAndParentResumeId(Long userId, Long parentResumeId);

    /** How many tailored resumes hang off this master. */
    @Query(
        "select count(d) from ResumeDoc d where d.user.id = :userId and d.parentResumeId = :parentId " +
        "and d.resume.role = com.dossier.api.domain.enumeration.ResumeRole.TAILORED"
    )
    long countTailoredChildren(@Param("userId") Long userId, @Param("parentId") Long parentId);

    /**
     * Rewrite the stored document and its hash after the server mirrored the resume's name or target into
     * {@code meta} (R3.9). A bulk update on purpose: it must not tick {@code @Version}, or an open editor's
     * next autosave would 409 after a rename in the header. If the stored PDF matched the old RENDER hash
     * (R3.7: {@code sha256(content|template|theme)}) it still matches (the name is not rendered), so
     * {@code exported_hash} follows to the new render hash and no re-render is queued.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
        "update ResumeDoc d set d.docJson = :docJson, d.contentHash = :hash, d.updatedAt = :at, " +
        "d.exportedHash = case when d.exportedHash = :oldRenderHash then :newRenderHash else d.exportedHash end where d.resumeId = :resumeId"
    )
    int mirrorMeta(
        @Param("resumeId") Long resumeId,
        @Param("docJson") String docJson,
        @Param("hash") String hash,
        @Param("oldRenderHash") String oldRenderHash,
        @Param("newRenderHash") String newRenderHash,
        @Param("at") java.time.Instant at
    );

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from ResumeDoc d where d.user.id = :userId")
    int deleteAllByUserId(@Param("userId") Long userId);

    // ---- the PDF job queue (R3.7). Every write below is a bulk update: a job-state change must never
    //      bump @Version, or the editor's next autosave would 409 because a worker touched the row. ----

    /**
     * Locks up to {@code limit} claimable rows - PENDING and due, or RUNNING with an expired lease - oldest
     * request first, skipping rows another worker has locked ({@code FOR UPDATE SKIP LOCKED}). Must run
     * inside the claiming transaction.
     */
    @Query(
        value = "select resume_id from resume_doc where pdf_next_attempt_at <= :now and " +
        "(pdf_status = 'PENDING' or (pdf_status = 'RUNNING' and pdf_lease_until < :now)) " +
        "order by pdf_requested_at limit :limit for update skip locked",
        nativeQuery = true
    )
    List<Long> lockClaimable(@Param("now") Instant now, @Param("limit") int limit);

    /** Leases the locked rows to {@code worker}; a row reclaimed from an expired lease counts that as an attempt. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
        "update ResumeDoc d set d.pdfAttempts = case when d.pdfStatus = 'RUNNING' then d.pdfAttempts + 1 else d.pdfAttempts end, " +
        "d.pdfStatus = 'RUNNING', d.pdfWorker = :worker, d.pdfLeaseUntil = :leaseUntil where d.resumeId in :ids"
    )
    int markRunning(@Param("ids") Collection<Long> ids, @Param("worker") String worker, @Param("leaseUntil") Instant leaseUntil);

    /** A lease that expired on its last allowed attempt: the worker is gone for good, stop retrying. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
        "update ResumeDoc d set d.pdfStatus = 'FAILED', d.pdfError = :error, d.pdfLeaseUntil = null, d.pdfWorker = null " +
        "where d.pdfStatus = 'RUNNING' and d.pdfLeaseUntil < :now and d.pdfAttempts + 1 >= :maxAttempts"
    )
    int failExpiredLeases(@Param("now") Instant now, @Param("maxAttempts") int maxAttempts, @Param("error") String error);

    /**
     * The stored PDF is the current render: READY. The {@code docVersion} predicate makes it atomic with
     * respect to a concurrent save (a save bumps the version, so this then matches nothing and the file is
     * discarded as stale).
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
        "update ResumeDoc d set d.exportedAt = :at, d.exportedHash = :hash, d.pdfStatus = 'READY', d.pdfAttempts = 0, d.pdfError = null, " +
        "d.pdfLeaseUntil = null, d.pdfWorker = null where d.resumeId = :resumeId and d.docVersion = :version"
    )
    int markReady(@Param("resumeId") Long resumeId, @Param("version") int version, @Param("hash") String hash, @Param("at") Instant at);

    /** Worker completion with the page count measured from the PDF bytes. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
        "update ResumeDoc d set d.exportedAt = :at, d.exportedHash = :hash, d.pdfPages = :pages, d.pdfStatus = 'READY', d.pdfAttempts = 0, d.pdfError = null, " +
        "d.pdfLeaseUntil = null, d.pdfWorker = null where d.resumeId = :resumeId and d.docVersion = :version"
    )
    int markReadyWithPages(
        @Param("resumeId") Long resumeId,
        @Param("version") int version,
        @Param("hash") String hash,
        @Param("pages") Integer pages,
        @Param("at") Instant at
    );

    /** A synchronous export just stored the current render: the row is READY and nothing is left to do. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
        "update ResumeDoc d set d.pdfStatus = 'READY', d.pdfAttempts = 0, d.pdfError = null, d.pdfLeaseUntil = null, d.pdfWorker = null " +
        "where d.resumeId = :resumeId"
    )
    int markReadyNow(@Param("resumeId") Long resumeId);

    /**
     * Records the outcome of a failed attempt (back to PENDING with a later attempt, or FAILED), only while
     * the row is still RUNNING and leased to {@code worker} (an empty {@code worker} matches any): a newer save that re-queued the row, or a
     * reclaim by someone else, makes a late report a no-op.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
        "update ResumeDoc d set d.pdfStatus = :status, d.pdfNextAttemptAt = :next, d.pdfAttempts = :attempts, d.pdfError = :error, " +
        "d.pdfLeaseUntil = null, d.pdfWorker = null where d.resumeId = :resumeId and d.pdfStatus = 'RUNNING' " +
        "and (:worker = '' or d.pdfWorker = :worker)"
    )
    int reschedule(
        @Param("resumeId") Long resumeId,
        @Param("worker") String worker,
        @Param("status") String status,
        @Param("next") Instant next,
        @Param("attempts") int attempts,
        @Param("error") String error
    );

    /**
     * "Do it now" (leaving the editor, Retry, a checkpoint): queue the row immediately if its stored PDF is not
     * the current render. A row that is RUNNING is left alone - its result is applied if it is still current.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
        "update ResumeDoc d set d.pdfStatus = 'PENDING', d.pdfRequestedAt = :now, d.pdfNextAttemptAt = :now, d.pdfAttempts = 0, " +
        "d.pdfError = null, d.pdfLeaseUntil = null, d.pdfWorker = null " +
        "where d.resumeId = :resumeId and d.pdfStatus <> 'RUNNING' and (d.exportedHash is null or d.exportedHash <> :renderHash)"
    )
    int requestNow(@Param("resumeId") Long resumeId, @Param("renderHash") String renderHash, @Param("now") Instant now);

    @Query("select count(d) from ResumeDoc d where d.pdfStatus = :status")
    long countByPdfStatus(@Param("status") String status);

    @Query("select min(d.pdfRequestedAt) from ResumeDoc d where d.pdfStatus = 'PENDING'")
    Instant oldestPendingRequestedAt();
}
