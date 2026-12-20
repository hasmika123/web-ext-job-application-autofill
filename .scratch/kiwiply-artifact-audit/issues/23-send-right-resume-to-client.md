# 4.1 Send the right resume to a client

Status: resolved
Triage: ready-for-agent
Type: task
Owner: Codex
Started: 2026-12-20

## Finding

The artifact's 4.1 finding is valid in the current Submissions flow:

1. `MktSubmissionsService.create` accepts an optional `resumeId`, but when the caller omits it the service falls back only to the consultant's primary resume.
2. `SubmissionDialogs.tsx` has no resume field, so the marketer cannot select the resume that belongs to the job.
3. The existing job-level choice already lives on `mkt_opportunity.pinned_org_resume_id`, but Submissions does not read it.
4. The create path does not verify `OrgResume.approvalStatus` or the existing approved-content pin before storing the resume snapshot, so a pending or stale version can be recorded.

The repository already contains the approval and job-pin contracts needed for the fix: `OrgResumeApproval`, `PinnedResumes`, the opportunity resume route, and the existing organization-scoped resume directory.

## Exact work

1. Add a Submissions resume-options read that resolves the consultant/job pair, uses the job's pinned organization resume as the default when it is approved, and otherwise exposes only approved, non-stale resumes in the consultant's scope.
2. Add a resume picker to the existing `NewSubmissionDialog` using the shared `@kiwiply/ui` `Select`. Send the selected `resumeId`, defaulting to the approved job pin or the approved primary resume.
3. Enforce the same rule server-side in `MktSubmissionsService.create`: an explicit, pinned, or primary resume must belong to the consultant and be approved/current; otherwise return the typed `RESUME_NOT_APPROVED` refusal without saving a submission.
4. Keep the existing submission snapshot and approved PDF download contract intact; Word export remains the separate 3.3 follow-up documented in ticket 17.

## Done looks like

- The New Submission dialog lets the marketer choose an approved resume for the selected consultant and job.
- An approved job pin is selected by default; without one, the approved primary resume is selected.
- A pending, rejected, stale, missing, cross-consultant, or metadata-only resume cannot be recorded as a client package.
- The API refuses direct requests as well as UI requests, and no row is saved on refusal.
- The submission stores the selected resume id, version, minor version, and update timestamp exactly as before.

## Evidence checked

- Artifact point 4.1: “Pick the resume (default: the one pinned to the job); only approved versions; download as PDF (and Word, 3.3).”
- `MktSubmissionsService.create` currently accepts `resumeId` and otherwise calls `findPrimaryResume`, with no resume approval gate.
- `SubmissionDialogs.tsx` currently submits only consultant, requirement, and optional note.
- `MktOpportunity.pinnedOrgResumeId` and `MktOpportunitiesService.pinResume` are the existing job-level resume choice.
- `OrgResumeApproval.isUsable` / `usesApprovedVersion` define the existing approved/current boundary, and `MktResumeDownloadService` already refuses unapproved or stale documents.

## Safety boundary

This ticket does not send applications, submit for a consultant, alter the consultant approval workflow, change the job-pin route, or work on the artifact's ignored “Launch and operations” section. It only makes the marketer's submission record use an explicit approved resume.

## Verification plan

- Add API unit coverage for approved default selection, job-pin default selection, explicit resume selection, cross-consultant refusal, unapproved/stale refusal, and no-save behavior.
- Add resource/BFF contract coverage for the resume-options read.
- Add web library and dialog coverage for the default picker and selected `resumeId`.
- Run focused API and web tests, `git diff --check`, and the relevant compile/typecheck commands. Docker-backed integration remains subject to the existing local environment blocker.

## Comments

### 2026-12-20 — Codex

Claimed after tracing the artifact point, the Submissions create path, the existing job-level pin, and the shared resume approval contract.

## Answer

Implemented and verified locally on `develop2`:

- Added `GET /mkt/submissions/options/resumes?consultantId=&requirementId=`. It resolves the assigned consultant/job pair, reads the existing opportunity pin, filters the consultant's live organization resumes through `OrgResumeApproval.isUsable`, and returns only approved/current choices. The approved job pin is the default; otherwise the approved primary resume is the default.
- Added the existing `@kiwiply/ui` `Select` to `NewSubmissionDialog`. The selected resume id is sent with the draft request, the picker is disabled until approved/current choices load, and the dialog explains when no eligible resume is available.
- Hardened `MktSubmissionsService.create` for direct API calls. Explicit, pinned, and primary resumes must belong to the selected consultant, have a Builder resume id, be `APPROVED`, and still match the approved content. Invalid choices return `RESUME_NOT_APPROVED` before save.
- Preserved the existing submission snapshot fields and approved PDF download behavior. Word export remains the separate 3.3 follow-up documented in ticket 17.
- Added API service/resource, BFF, web data-layer, and dialog regression coverage. The artifact's entire “Launch and operations” section remains intentionally ignored.

Evidence:

- API focused tests: `MktSubmissionsServiceTest` and `MktSubmissionsResourceTest` passed.
- Web focused tests: `SubmissionsPage.test.tsx` and `submissions.test.ts` passed, 31 tests total.
- Web TypeScript check passed.
- ESLint passed for all changed web files.
- `git diff --check` passed.

Docker-backed integration and a live tenant/browser verification remain subject to the existing local environment blocker. No commit or push was made.

## Resolution comment

### 2026-12-20 — Codex

Resolved after the resume picker, job-pin default, approval/currentness gate, API/BFF contract, focused tests, typecheck, lint, and diff validation passed locally. The work remains uncommitted and unpushed for review.
