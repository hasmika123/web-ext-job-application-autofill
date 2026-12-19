# 2.1 Never silently use a wrong resume

Status: resolved
Triage: ready-for-human
Owner: Codex
Started: 2026-12-17

## Finding

The artifact's point 2.1 is a confirmed extension bug. When a Prepare job contains an explicit `resumeId`, the service worker tries that resume but treats an unavailable result as `null`; the caller then runs the normal picker and may attach another live resume. Archived pinned resumes were also accepted when their local file was still present.

## Exact work

1. Keep the named `resumeId` authoritative for Prepare jobs.
2. Fail closed when the named resume is missing, archived, offline, record-only, or its file cannot be loaded.
3. Never call the normal default picker after an explicit pinned-resume failure.
4. Stop before `JAF_BATCH_FILL` and show the exact resume ID and label in the existing Prepare panel reason area.
5. Preserve normal default selection when a job has no `resumeId`.
6. Add regression coverage for missing/offline download, archived pinned resume, no attachment available, and successful normal selection.

## Evidence before implementation

- `job-autofill/src/background/service-worker.js` loaded `job.resumeId`, returned only when `loadPinnedResume()` succeeded, and otherwise fell through to `JAF.sync.chooseResume()`.
- `loadPinnedResume()` returned `null` for a failed download but did not reject `archived` records before using a local file.
- `job-autofill/src/lib/prepare-batch.js` accepted any mirror object with a usable profile and sent `JAF_BATCH_FILL`, with no blocked pinned-resume contract.
- Existing sync tests covered `chooseResume()` and failed downloads in isolation, but no test asserted that an explicit pinned ID must not be replaced.

## Safety boundary

Synthetic resume IDs and blobs only. No real job, account, resume, browser profile, production API, or submission was used. The artifact's entire “Launch and operations” section remains ignored.

## Comments

### 2026-12-17 — Codex

Ticket created and claimed. A red loop reproduced the exact symptom: pinned resume 99 fell back to resume 12, and the preparer sent a fill for an unavailable pinned resume.

### 2026-12-17 — Codex — implementation

Implemented the fail-closed boundary:

- `loadBatchMirror()` now returns a blocked marker for an explicit pinned ID when the exact resume cannot be loaded, instead of selecting another resume.
- `loadPinnedResume()` rejects archived pinned records before using a local file or downloading one.
- `createPreparer()` returns `NEEDS_INPUT` before `JAF_BATCH_FILL` for a blocked pin, with `Resume not ready: resume <id> (<label>) could not be loaded`.
- The existing panel summary resolves the dynamic reason to recovery guidance, so the exact pinned ID/label remains visible to the consultant.
- The normal picker remains unchanged when no explicit `resumeId` exists.

Verification:

- `node test/resume_pinning.test.js` — 7 passed.
- `node test/prepare_batch.test.js` — 220 passed.
- `npm.cmd test --workspace job-autofill` — passed; all extension suites are green, including `[resume-pinning] 7 passed` and `[prepare_batch] 220 passed`.
- `npm.cmd run typecheck --workspace job-autofill` — passed.

## Answer

Point 2.1 is resolved locally. An explicit job resume is now authoritative: if it is unavailable, offline, record-only, or archived, the extension stops with `Resume not ready` and shows the exact resume ID/label instead of attaching another resume. Normal default selection still works when no `resumeId` is supplied. No browser submission, production account, or real resume was used.
