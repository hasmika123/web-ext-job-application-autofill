# 3.4 Consistent PDF page counts

Status: partial-code-complete
Triage: ready-for-human
Type: task
Owner: Codex
Started: 2026-12-19

## Finding

The artifact identified a real contract gap, but the audit did not claim a live visual mismatch without a browser/PDF-worker run. The editor's Print layout measured page count from browser DOM height, while the PDF export already measured the actual Chromium PDF page count. The web export route did not send that measured value when it recorded the export, and the API had no field to retain it. Therefore the UI could not distinguish an exact downloadable-file count from a client-side preview estimate.

The red regression proves the seam: the export mock returned `pages: 1`, but the recorded request contained only the render hash in the no-fit path and hash/sourceHash/fitStep in the fit path. The seven affected route cases all failed on the missing `pages` property before the fix.

## Exact work and fix

1. Add nullable `resume_doc.pdf_pages` through Liquibase. A null value means that no export has recorded a measured page count yet; it does not invent a count for an old stored PDF.
2. Persist the measured count in both real export paths:
   - the PDF worker's version-guarded READY update receives the `pages` value from the internal multipart contract;
   - the synchronous web export sends `pages` in `POST /api/profile/resumes/{id}/export-recorded`, including the automatic-fit path.
   The service rejects non-positive page counts and keeps old callers compatible by treating an omitted count as unavailable.
3. Return the value through `ResumePdfDTO.pdf.pages`, the resume list projection, and resume metadata. The status remains the authority: the UI only treats `pages` as exact when status is `READY`.
4. Keep the existing browser measurement for preview geometry, but label it as a preview while the PDF is `PENDING`, `RUNNING`, `STALE`, `FAILED`, or `NONE`. Once a READY count exists, use it for the page boxes, labels, budget warning, and footer summary.
5. Cover the export payload, READY-count override, and pending label with focused regressions. Keep the existing integration assertion that the worker's stored PDF returns `pdf.pages`.

## Evidence and implementation

- `web/src/lib/pdf.ts` already counts actual PDF `/Type /Page` objects and returns `ExportResult.pages`; `web/src/app/api/resumes/[id]/export/route.ts` now forwards that value in both record bodies.
- `api/src/main/java/com/dossier/api/service/ResumePdfJobService.java` receives `pages` from the internal worker endpoint; it now writes the positive page count through `markReadyWithPages`.
- `api/src/main/java/com/dossier/api/domain/ResumeDoc.java` and `api/src/main/resources/config/liquibase/changelog/20261211020000_resume_pdf_pages.xml` define the persisted field.
- `api/src/main/java/com/dossier/api/service/dto/ResumePdfDTO.java`, `ResumePdfState.java`, `ResumeDocService.java`, `ProfileService.java`, and `ResumeMetaService.java` expose the same stored value to the existing status surfaces.
- `web/src/components/app-v3/resume-builder/views/PrintLayoutView.tsx` now distinguishes the stored READY count from the measured preview; `ResumeEditor.tsx` passes the current PDF status/count into it.
- `docs/RESUME-BUILDER-DESIGN.md` now documents `pdf_pages` and the status/preview rule.

## Verification

- Red-first `npm.cmd run test:unit -w web -- --run src/app/api/resumes/[id]/export/export.route.test.ts`: failed in 7 cases because `pages: 1` was expected but absent from the recorded request.
- After the fix, `npm.cmd run test:unit -w web -- --run src/app/api/resumes/[id]/export/export.route.test.ts src/components/app-v3/resume-builder/views/PrintLayoutView.test.tsx`: passed, 2 files / 30 tests.
- `npm.cmd run lint -w web --` on the six changed web files: passed.
- `api/gradlew.bat compileJava`: passed; only existing MapStruct/annotation warnings were emitted.
- `git diff --check`: passed; only existing line-ending warnings were reported.

## Remaining evidence

The focused API integration command `api/gradlew.bat integrationTest --tests com.dossier.api.web.rest.ResumePdfJobIT` compiled the tests but could not load the Spring context because Testcontainers reported `Could not find a valid Docker environment`; 36 integration tests consequently failed before their assertions. No real PDF worker, database migration, tenant, or browser session was used.

The web full typecheck is also not a clean signal in this checkout: it stops in pre-existing generated `.next/dev/types/validator.ts` versus `.next/types/routes` conflicts, not in the changed 3.4 source files. Boundary/long-bullet/font-fallback PDF fixtures and a live browser comparison remain follow-up evidence, not completed claims.

The artifact's entire “Launch and operations” section remains intentionally ignored.

## Answer

3.4 is code-complete locally for authoritative page-count propagation and pending/READY UI behavior. It is not fully live-verified until Docker-backed worker integration and a browser comparison can run.

## Comments

### 2026-12-19 — Codex

Created the red export regression, persisted the exact PDF page count through the worker and synchronous export paths, updated the status/meta contracts and Print layout, then reran focused web tests and API compilation successfully. Changes remain local; no commit or push was performed.
