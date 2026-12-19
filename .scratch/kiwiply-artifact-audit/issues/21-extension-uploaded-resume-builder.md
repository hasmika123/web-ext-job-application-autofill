# 3.7 Extension-uploaded resumes in the builder

Status: resolved
Triage: ready-for-agent
Type: task
Owner: Codex
Started: 2026-12-19

## Finding

The artifact marks extension-uploaded resumes as open because an extension upload creates the consultant's `Resume` row, but does not create the matching `ResumeDoc`. The organization directory can therefore link the row while the marketer's Builder request has no document to load and returns 404.

The web owner flow already has the correct conversion contract: upload the file, then `POST /api/profile/resumes/{id}/doc/import`. That service is owner-scoped, idempotent, preserves the uploaded original, changes the resume to `BUILT`, and publishes the content change that refreshes the organization directory projection. The extension allow-list currently permits the row create and file upload but not this existing import endpoint, and the extension save flow never calls it.

## Exact work

1. Add the existing owner-scoped Builder import call to the extension's tracking-provider contract and Kiwiply provider.
2. Permit only `POST /api/profile/resumes/{id}/doc/import` for an extension token; do not broaden marketer act-for access or add a new document-writing endpoint.
3. In the extension save flow, upload the reviewed file first, then import the same resume into Builder. Keep the resume row if either operation fails and return a specific warning so the user can retry; do not silently claim the Builder copy exists.
4. Add focused regression tests for the provider request and extension route allow-list. Use the existing API import and organization Builder coverage as the server-side contract evidence.

## Done looks like

- A resume saved from the extension has a `ResumeDoc` before it is opened from the organization Builder.
- The linked organization row keeps the same resume id, and the existing marketer act-for Builder route can load that document instead of returning 404.
- The original uploaded file remains available through the existing original/file behavior.
- The endpoint remains owner-scoped and idempotent; a marketer still cannot import or create a document through act-for mode.
- The extension continues to preserve a saved row when file/import work fails and tells the user what needs retrying.

## Evidence checked

- Artifact section 3.7: “Extension-uploaded resumes in the builder”; the reported failure is an uploaded resume with no Builder document and Edit returning 404.
- `job-autofill/entrypoints/panel/services.ts`: the extension creates `/api/profile/resumes`, uploads `/api/resumes/{id}/file`, and never calls `/doc/import`.
- `api/src/main/java/com/dossier/api/service/ProfileService.java`: profile/extension creates are forced to `ResumeKind.UPLOADED` and publish the create event without creating a `ResumeDoc`.
- `api/src/main/java/com/dossier/api/service/ResumeDocService.java`: `importUploaded` is the existing idempotent owner conversion, creates the seeded document, preserves the original, and publishes `CONTENT_CHANGED`.
- `api/src/main/java/com/dossier/api/config/ExtensionRoutes.java`: the extension allow-list has create/list/update/delete and file routes but no Builder import route.
- `web/src/lib/resume-editor-data.ts`: the owner web Builder already retries with `/doc/import` when the initial document is missing; the marketer `actFor` path deliberately does not import on behalf of the owner.
- `api/src/main/java/com/dossier/api/service/ent/resumes/OrgResumeLinkService.java`: the organization row is linked on create and refreshed on `CONTENT_CHANGED`, so importing after the extension upload completes the existing projection lifecycle.

## Safety boundary

This ticket does not let marketers import a consultant's document, does not change `ActForBuilderGate`, and does not change the meaning of the organization approval lifecycle. It reuses the existing owner-only import contract and adds only the extension's missing call.

## Comments

### 2026-12-19 — Codex

Claimed for implementation after tracing the extension upload, Builder import, extension route filter, and organization-link event paths.

## Answer

Implemented and verified on `develop2`:

- Added `importUploadedResume` to the extension tracking-provider contract and Kiwiply provider. It calls the existing owner-only `POST /api/profile/resumes/{id}/doc/import` route with numeric id validation.
- Added only that route to `ExtensionRoutes`; the endpoint still resolves the authenticated owner's resume, remains idempotent, and does not enter the marketer act-for allow-list.
- Updated the panel save flow to upload the reviewed file first, then import the same resume into Builder. The existing organization-link listener receives the resulting content change and refreshes the linked directory projection before a marketer opens it.
- Preserved the existing saved-row behavior. A file-upload or Builder-import failure leaves the row in place and returns a specific retry warning instead of reporting a fully ready resume.
- Added focused provider and extension-route regressions.

Evidence:

- `job-autofill`: `node test/tracking.test.js` — 101 passed, 0 failed.
- `job-autofill`: WXT production build — passed.
- `job-autofill`: TypeScript `--noEmit` check — passed.
- `api`: `./gradlew.bat test --tests com.dossier.api.config.ExtensionRoutesTest` — BUILD SUCCESSFUL.
- `git diff --check` — passed.
- The existing `ResumeSourcesIT` upload/import contract was selected for the integration check, but the dedicated `integrationTest` could not start the Spring context because Testcontainers rejected the machine's malformed PATH entry (`:\Users\rs916\Downloads\ngrok-v3-stable-windows-amd64`). This is an environment blocker, not an application assertion failure.

## Resolution comment

### 2026-12-19 — Codex

Resolved after the extension call, route allow-list, focused regressions, TypeScript check, production build, and diff validation passed. Docker-backed integration remains pending until the local Testcontainers/PATH environment is corrected.
