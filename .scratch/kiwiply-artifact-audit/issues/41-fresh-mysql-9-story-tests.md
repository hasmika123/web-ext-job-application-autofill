# 41 — Fresh MySQL 9 migration and story tests

Status: partial-code-complete
Triage: needs-triage
Type: task
Owner: Codex
Started: 2026-12-22

Artifact point: 6.12
Artifact title: Fresh database on MySQL 9, and the story tests

## Finding

The artifact marks 6.12 **OPEN**, size **M**. Its finding is that two operations migrations add foreign keys onto `hr_employee(org_id, id)`, which strict MySQL may reject, and that the end-to-end story suites last ran on 18 October.

The repository evidence splits this into two separate checks:

1. The checked-in fresh-database order creates `uk_hr_employee_org_id` inside `ent-ops-1` before `ent-ops-2` and `ent-ops-3` add child foreign keys. The old “fresh database always fails” wording is therefore not proven by the source alone.
2. The failure is reproducible when `hr_employee` already exists without that composite key. MySQL 8.4.9 with `restrict_fk_on_non_standard_key=ON` returns `ERROR 6125: Missing unique key ... in the referenced table 'hr_employee'` when adding the employee-note FK. This is a real upgrade/partial-rollout path because `ent-ops-1` is guarded by `tableExists` and can be `MARK_RAN`.

## Exact work

1. Add an additive Liquibase guard before `20261101010000_ent_ops_data.xml`. If `hr_employee` already exists and no unique key has exactly `(org_id, id)`, add `uk_hr_employee_org_id`. If the table is absent or the key already exists, `MARK_RAN` and let the existing operations changelog own fresh creation.
2. Add a real-MySQL schema assertion that the composite parent key exists and that the two affected child foreign keys are present.
3. Run the real-stack story suite from `docs/enterprise-v2/real-stack-runbook.md` and record the result. Do not mark stories green from static inspection or unit tests.

## Evidence / repro

- Local setup: `C:\xampp\htdocs\kiwi\LOCAL_SETUP.txt` documents the MySQL 8.4 binary on port 3307. The prior data directory is incomplete (`ibdata1` is absent), so it was not modified.
- A fresh task-specific MySQL 8.4.9 instance is running on 127.0.0.1:3307 with `restrict_fk_on_non_standard_key=ON`.
- Minimal failing repro: an `hr_employee` table with only its primary key rejects the composite child FK with MySQL `ERROR 6125`.
- Minimal passing repro: adding the unique `(org_id, id)` key first allows the same child FK.
- `api/.../20261101010000_ent_ops_data.xml` creates the key in `ent-ops-1`, but its `tableExists` precondition can skip the whole changeset for an existing table.
- `docs/HANDOFF-REMAINING-GAPS.md` explicitly recommends an additive, precondition-guarded fix and a real MySQL 9 reproduction before changing the old changesets.

## Verification boundary

- The focused MySQL repro is red/green locally: MySQL 8.4.9 with `@@restrict_fk_on_non_standard_key = 1` rejects the child FK without the composite parent key and accepts it after the key is present. This is the available local strict-MySQL verifier; it is not a claim that MySQL 9.2 was installed.
- The broken-revert compile blocker is fixed locally. The exact `OrgLicenseCatalog` implementation was restored, and the quantity-aware compatibility overloads were restored in `LicenseChangeApplier` and `LocalBillingApplier`. `gradle compileJava --console=plain` now completes successfully; only the existing mapper/deprecation warnings remain.
- Fresh strict-MySQL Liquibase startup is fixed. The `hr_employee` repair guard, the analogous `org_webhook` guard discovered during the fresh run, and the checksum-preserving webhook changeset update all applied. `databasechangelog` contains the guard changesets and the affected foreign keys are present.
- Fresh API startup is verified on port 18183 against the task-specific MySQL 3307 database. `/management/health` returned `{"status":"UP","groups":["liveness","readiness"]}`. Four constructor-wiring defects in the new reports/webhook beans and the invalid plain transaction on the `AFTER_COMMIT` webhook listener were also corrected so Spring can boot; the listener now uses `REQUIRES_NEW`.
- The targeted `WebhookDispatcherTest` command could not reach test execution because the existing test source set fails compilation in `AdminOrgSuspendEvictsTenantCacheTest` (`AdminOrgService` constructor argument mismatch). That mismatch is outside this ticket.
- The production web build now passes after reinstalling only the generated dependency tree from the unchanged lockfile (`npm ci --ignore-scripts`); no tracked package file changed.
- The documented real-stack story suite was first run with three workers and produced **128 passed, 4 skipped, 57 failed** out of 189. The 15.6-minute run also allowed the shared 15-minute demo JWTs to expire, so that result included authentication noise.
- A stable rerun was then made with fresh persona sign-ins, one worker, `STORY_VIDEO=off`, the production web build, strict-MySQL API, `DEMO_ALLOW_WRITES=true`, and Playwright ffmpeg already installed. Result: **146 passed, 4 skipped, 39 failed** out of 189. The earlier `TOKEN_WRONG_WORLD` failures disappeared; the remaining failures are reproducible product/test clusters (stale dashboard and coming-soon assertions, inbox journeys, owner-activation flows, role-denial assertions, job-link data expectations, and a few UI flow failures). They are not evidence of a failed strict-MySQL migration, but the story gate is still not green.

## Answer

6.12 is complete for the strict-MySQL migration and API compile/startup work, and the story suite has a trustworthy recorded real-stack result. It is **not fully resolved as a single ticket** because 39 story tests remain red and require separate, non-6.12 triage; marking the point resolved now would hide that evidence. No commit or push was made, and unrelated worktree changes were preserved.
