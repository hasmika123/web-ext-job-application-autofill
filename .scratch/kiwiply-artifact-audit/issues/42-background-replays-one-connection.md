# 42 — Background replays: one connection at a time

Status: resolved
Type: task
Owner: Codex
Started: 2026-12-23

Artifact point: 6.13
Artifact title: Background replays: one connection at a time

## Finding

The Claude artifact marks 6.13 **OPEN**, size **S**. Its finding is that the replay after a consultant is linked already runs on `OrgReplayExecutorConfiguration`, but the sibling replays after a sharing change and after a new resume still start `REQUIRES_NEW` work inside the committing request and briefly hold two database connections. The artifact names `OrgResumeLinker` and `PipelineApplicationLinker` and calls out `onShareScopeChanged` and `onResumeCreated`.

## Exact work

The existing `orgReplayExecutor` is the single approved executor for these replays. This slice:

1. Routes `PipelineApplicationLinker.onShareScopeChanged` through that executor and carries the organization explicitly with `TenantScoped.wrap`.
2. Routes `OrgResumeLinker.onShareScopeChanged` through the same executor and carries the organization explicitly with `TenantScoped.wrap`.
3. Routes `OrgResumeLinker.onResumeCreated` through the same executor with an explicitly unscoped wrapper because the event discovers all active organization seats for the owner.
4. Keeps the existing `onConsultantProfileLinked` executor path unchanged and preserves the inline fallback used by isolated unit construction when no executor is supplied.

No repository-only Enterprise V2 ticket was used as a substitute for artifact point 6.13; the source classes above are the implementation seams named by the artifact.

## Evidence checked

- Claude artifact point 6.13, **Background replays: one connection at a time**, **OPEN**, **S**; exact card text was read from the rendered public artifact link on 2026-12-23.
- `api/src/main/java/com/dossier/api/config/OrgReplayExecutorConfiguration.java`: the existing one-queue replay executor and its connection-lifetime rationale.
- `api/src/main/java/com/dossier/api/service/ent/consultant/PipelineApplicationLinker.java`: the profile-linked replay was already queued, while the sharing replay was inline.
- `api/src/main/java/com/dossier/api/service/ent/resumes/OrgResumeLinker.java`: the profile-linked replay was already queued, while sharing and new-resume replays were inline.
- `api/src/main/java/com/dossier/api/service/ent/consultant/PipelineApplicationLinkWork.java` and `api/src/main/java/com/dossier/api/service/ent/resumes/OrgResumeLinkWork.java`: the replay work opens `REQUIRES_NEW` transactions.
- `docs/enterprise-v2/60-job-phase1-contract.md` and `docs/enterprise-v2/adr/ADR-022-scalability-design-for-two-run-one.md`: tenant-scoped linker behavior and the accepted no-new-infrastructure boundary.

## Regression coverage

- `PipelineApplicationLinkerTest.sharingReplayIsQueuedUntilTheCommittingCallbackHasReturned` proves the application replay is submitted and does not run inline.
- `OrgResumeLinkerTest.sharingReplayIsQueuedUntilTheCommittingCallbackHasReturned` proves the resume replay is submitted and does not run inline.
- `OrgResumeLinkerTest.newResumeReplayIsQueuedUntilTheCommittingCallbackHasReturned` proves the new-resume replay is submitted and does not run inline.
- Each test then runs the queued task and verifies the existing work seam is invoked.

## Verification boundary

- `gradle compileJava --console=plain` passes after the listener changes; only existing mapper warnings remain.
- The focused replay-listener run passed after compiling only the existing `ConWorld` fixture plus the two listener test classes: **all targeted tests passed**.
- The normal full test source set remains blocked by five unrelated existing compilation errors in `AdminOrgSuspendEvictsTenantCacheTest`, `OpsSchemaIT`, and `PublicTenantServiceTest`; no fixes for those were included here.
- `git diff --check` passes. No live production connection-pool measurement or deployment verification was performed.

## Answer

6.13 is **resolved locally**: all artifact-named replay paths now hand off to the existing executor after commit, with explicit tenant context where an organization is known and explicit unscoped execution for the cross-organization new-resume scan. No commit or push was made, and unrelated worktree changes were preserved.
