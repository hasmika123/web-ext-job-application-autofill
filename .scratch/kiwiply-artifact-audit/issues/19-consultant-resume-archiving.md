# 3.5 Let consultants archive resumes

Status: resolved
Triage: ready-for-agent
Type: task
Owner: Codex
Started: 2026-12-19

## Finding

The artifact says the consultant resume cap tells a consultant to "archive one", but the organization workspace currently refuses archive and primary changes for directory-linked resumes. The consultant can therefore reach the cap without a self-service way to free a live slot.

The artifact's decision 2 recommends that consultants may archive their own resumes; resumes made or edited by a marketer remain controlled by the marketer or organization admin. Existing code identifies marketer-managed rows as `ORG_MANAGED`, and the organization directory row is the server-side source for consultant workspace resume actions.

## Exact work

1. Add an organization-directory archive state and migration, preserving existing rows as active.
2. Allow a consultant to archive or restore an own, non-marketer-managed resume from My Resumes.
3. Refuse consultant archive/restore of marketer-managed (`ORG_MANAGED`) resumes with an explicit conflict.
4. Keep primary invariants: an archived resume cannot be primary; archiving the only active primary requires another active resume to be selected first; restoring a resume may become primary only when no active primary exists.
5. Keep the underlying Resume Builder row in sync so the existing live-resume cap excludes archived linked resumes.
6. Return archive state to the consultant page and add active/archived views and row actions using the existing workspace UI components.
7. Add API and web regression coverage for ownership, marketer-managed refusal, primary safety, restore, and cap-visible state.

## Done looks like

- A consultant can archive an own active resume and restore it later.
- The archived row is excluded from active resume choices and live-cap counting but remains recoverable in the archived view.
- A marketer-managed resume cannot be archived by the consultant.
- The primary resume cannot be archived while another active resume exists; the response explains the required action.
- Foreign consultants and non-consultant roles receive the existing generic 404.
- The API and UI tests cover the complete action path.

## Evidence checked

- Artifact section 3.5: the current cap message says "archive one", while archiving is blocked; recommended ownership is consultant for their own resumes and marketer/admin for marketer-made resumes.
- `OrgResumePolicy` currently documents and enforces `delete / archive` as refused in consultant organization mode.
- `ConsultantResumesResource` has no archive/restore route, and `ConsultantResumesDTO.ResumeRow` has no archive field.
- `ConsultantResumesPage` has no archive action; the builder header also hides archive in consultant mode.
- `ProfileService` counts non-archived `Resume` rows for the organization cap, so linked rows must keep that state synchronized.

## Safety boundary

No hard delete is added. No marketer/admin archive workflow is invented in this ticket; consultant requests for marketer-managed rows fail closed until the existing marketer/admin surface owns that action. No application is submitted or external account is changed.

## Comments

### 2026-12-19 — Codex

Claimed for implementation after verifying the artifact section and the existing organization resume policy.

## Answer

Implemented and verified on `develop2`:

- Added a non-destructive `org_resume.archived` state and Liquibase migration. Existing rows default to active.
- Added consultant-owned archive/restore through the existing My Resumes PATCH route. Marketer-managed `ORG_MANAGED` rows return `409 MARKETER_MANAGED`.
- Preserved primary safety: an archived row cannot be primary; a current primary with another live resume requires the consultant to choose the replacement first; restoring fills primary only when no live primary exists.
- Synchronized linked Resume Builder rows so the existing account cap and default-resume logic see the same archive state.
- Removed archived rows from live tiles, cap counts, source pickers, marketer resume views, opportunity usability, application/job primary selection, and career seeding. Archived rows remain visible in an Archived tab for recovery.
- Added API and web coverage for archive/restore, cap state, primary protection, managed-row refusal, ownership isolation, and the row-menu action.

Evidence:

- `api`: `./gradlew.bat test` — BUILD SUCCESSFUL.
- `web`: focused Vitest — 2 files, 26 tests passed.
- `web`: focused ESLint — passed.
- `git diff --check` — passed.
- Docker-backed `ConsultantResumesResourceIT` remains environment-blocked because Testcontainers cannot find a Docker environment; no assertion failure was observed.
