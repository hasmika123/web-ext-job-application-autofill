# 3.3 Marketer-approved PDF download

Status: partial-code-complete
Triage: ready-for-human
Type: task
Owner: Codex
Started: 2026-12-19

## Finding

The artifact correctly identified a marketer-facing document gap, but the repository had two different download surfaces. The consultant page had an HTML/print-oriented action, while the Marketing Resumes board stored organization-resume metadata and disabled its download control. The board therefore could show a resume version without giving the marketer the approved builder document.

The repository does have a generated PDF source of truth: the Resume Builder stores a `resume_doc` PDF and its current object key after the PDF job reaches `READY`. The documented DOCX exporter is only a planned capability; no DOCX renderer, storage path, or download contract exists in this checkout. Implementing a DOCX link without that source would be an unsupported claim.

## Exact work and fix

1. Add a server-side organization-resume download service that accepts only the board's already scoped `OrgResume` link and checks the linked record before looking up bytes.
2. Allow the download only when the resume is a current approved built resume: not archived, not stale against the approved content hash, with a `READY` current PDF and an owner-scoped resume storage key.
3. Make `hasFile` true only when storage reports a positive-size object. If storage is missing or empty, keep the row disabled and return an explicit coded 404 instead of pretending that metadata is a file.
4. Stream the approved PDF through `GET /api/orgs/{orgId}/mkt/resumes/{id}/download`, preserving the safe attachment filename, `application/pdf`, `nosniff`, and `no-store` headers. Keep scope/permission enforcement in the API before file lookup and audit a successful export.
5. Make the existing marketer table link to that BFF route only for `hasFile=true`; retain the existing disabled “No file stored” state for unavailable rows.
6. Keep DOCX open. A future DOCX implementation needs a real exporter, storage/readiness state, content type, filename, and the same approval/scope tests before the UI can advertise it.

## Evidence and implementation

- `docs/RESUME-BUILDER-DESIGN.md` documents the existing stored PDF export and lists DOCX export as a future R7.3 capability; it does not provide a DOCX implementation.
- `docs/enterprise-v2/30-resume-management.md` requires organization export to respect ownership, consent, and current approval.
- `api/src/main/java/com/dossier/api/service/ent/mkt/resumes/MktResumeDownloadService.java` checks approval, built kind, archive state, stale approval hash, current PDF readiness, owner-scoped key, positive-size object metadata, and non-empty bytes.
- `api/src/main/java/com/dossier/api/service/ent/mkt/resumes/MktResumesService.java` computes `hasFile` from the same service and resolves board scope before download lookup.
- `api/src/main/java/com/dossier/api/web/rest/ent/mkt/MktResumesResource.java` returns the approved PDF as an attachment through the organization permission boundary.
- `web/src/app/api/orgs/[orgId]/mkt/resumes/[id]/download/route.ts` relays binary bytes and safe headers; `web/src/components/ent/marketer-ws/resumes/ResumesPage.tsx` uses the existing table action styling and only enables the link when the API reports real bytes.

## Verification

- `api/.\gradlew.bat test --tests com.dossier.api.service.ent.mkt.resumes.MktResumeDownloadServiceTest --tests com.dossier.api.service.ent.mkt.resumes.MktResumesServiceTest --tests com.dossier.api.web.rest.ent.mkt.MktResumesResourceTest --no-daemon` — passed: `BUILD SUCCESSFUL`, 14 focused tests.
- `npm.cmd run test:unit -w web -- --run src/components/ent/marketer-ws/resumes/ResumesPage.test.tsx src/app/api/orgs/[orgId]/mkt/resumes/[id]/download/route.test.ts` — passed: 2 files, 23 tests.
- `git diff --check` — passed; only existing line-ending warnings were reported.
- The API regression covers approved/current PDF, pending approval, archived, PDF not ready, missing object, safe response headers, and scope-before-file behavior. The web regressions cover disabled rows, enabled scoped links, binary pass-through, API refusals, invalid IDs, and network failure.

## Remaining evidence

No real organization tenant, production storage object, PDF worker run, or browser download was used. A live no-submit verification must confirm that an approved builder PDF reaches `READY`, the object key is present, `hasFile` becomes true, and the downloaded bytes open as the expected resume. DOCX remains unimplemented and must not be reported as delivered.

The artifact's entire “Launch and operations” section remains intentionally ignored.

## Answer

The approved current builder PDF path is implemented and locally regression-tested. The marketer now gets a real download link only when approval, freshness, readiness, scope, and object existence all pass. The point is not fully closed: DOCX has no existing exporter in the repository, and the PDF path still needs live tenant/storage/browser evidence.

## Comments

### 2026-12-19 — Codex

Created the service, API response, BFF binary relay, UI link, and focused regressions. No commit or push was performed.
