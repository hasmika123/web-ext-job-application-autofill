# 4.2 One submission per consultant per job

Status: resolved
Triage: ready-for-agent
Type: task
Owner: Codex
Started: 2026-12-20

## Finding

The artifact's 4.2 finding is valid in the current Submissions create path:

1. `MktSubmissionsService.create` checks for an existing live row and then inserts a new row in a separate operation.
2. `mkt_submission` has no database uniqueness rule for the live `(org_id, consultant_id, requirement_id)` pair, so two requests that pass the check together can both insert.
3. The existing `archived_at` column means a normal unique constraint on the three columns would be wrong: withdrawn history rows must remain allowed while only one live row is permitted.
4. The demo seeder is not the source of a duplicate pair: it creates one record per `talent_application`, and `talent_application` already has `uk_talent_application_pair` for the same tenant/job/consultant key.

## Exact work

1. Add a MySQL generated live marker to `mkt_submission`: `0` while `archived_at` is null and `NULL` after archival.
2. Add a unique index over `(org_id, consultant_id, requirement_id, live_marker)` so only one live row can exist per organization, consultant, and job while archived history remains insertable.
3. Add a migration precondition that halts rather than silently applying if existing live duplicates are found.
4. Flush the create insert immediately and translate only the new pair-constraint violation to the existing typed `SUBMISSION_EXISTS` 409 response. The read check remains for the normal friendly path; the database constraint closes the race.
5. Add focused unit and integration-contract coverage for the constraint, the conflict mapping, and the archived-row behavior.

## Done looks like

- Two concurrent create requests cannot create two live records for the same organization, consultant, and job.
- The losing request returns the existing `SUBMISSION_EXISTS` conflict instead of an untyped server error.
- A withdrawn/archived historical row does not block a new live record for the same pair.
- Existing tenant isolation, resume approval, audit, and event behavior remains unchanged.
- Migration refuses to proceed if pre-existing live duplicates need manual cleanup.

## Evidence checked

- Artifact point 4.2: “One submission per consultant per job”; the stated gap is a read-then-insert race with no unique key or version lock.
- `MktSubmissionsService.create` performs `existsByOrgIdAndConsultantIdAndRequirementIdAndArchivedAtIsNull`, then `save`.
- `20261104030000_mkt_submissions.xml` has unique keys for `(org_id, id)` and `(org_id, code)` only.
- `20261019010000_ent_talent.xml` has `uk_talent_application_pair` on `(org_id, requirement_id, consultant_id)`.
- `MktSubmissionsDemoSeeder` skips organizations that already have submissions and creates one row per application.
- Existing migrations use MySQL generated stored markers to enforce uniqueness for live/active rows while allowing archived history.

## Safety boundary

This ticket does not submit applications, send anything to a client, alter consultant approval, change resume selection, or work on the artifact's ignored “Launch and operations” section. It only makes the marketer's submission record unique for one live consultant/job pair.

## Verification plan

- Run the focused `MktSubmissionsServiceTest` and add a database-backed assertion to `MktSubmissionsIT` for the unique live pair and archived-row reuse.
- Compile the API test sources.
- Run `git diff --check` and inspect the final diff for unrelated changes.
- Docker-backed integration remains subject to the existing local environment blocker if Docker is unavailable.

## Comments

### 2026-12-20 — Codex

Claimed after tracing the artifact point, the service create transaction, the repository contract, the Liquibase schema, and the demo seed path. The 4.1 commits are already pushed and synchronized on `develop2`; this 4.2 work will remain local until separately authorized for publication.

## Answer

Implemented and verified locally on `develop2`:

- Added `20261220010000_mkt_submission_live_pair.xml` and registered it in `master.xml`. The migration halts if existing live duplicates are present, adds a MySQL stored generated marker (`0` for live, `NULL` for archived), and creates `uk_mkt_submission_live_pair` over `(org_id, consultant_id, requirement_id, live_pair_key)`.
- Changed the create path to `saveAndFlush` so the database guard is evaluated before the submission event and audit row. A violation of the new constraint is translated to the existing typed `SUBMISSION_EXISTS` 409; unrelated integrity failures still propagate.
- Added a service regression for the race/conflict mapping and a database-backed integration assertion for one live row plus archived-row replacement.
- Preserved the existing read-side duplicate check, tenant foreign keys, resume approval gate, audit, event, and no-submit behavior.

Evidence:

- `MktSubmissionsServiceTest`: 30 tests passed.
- Focused `MktSubmissionsResourceTest` plus `MktSubmissionsServiceTest`: passed.
- API test sources compiled successfully.
- Both Liquibase XML files parse successfully and the new changelog is registered in `master.xml`.
- `git diff --check` passed.
- `MktSubmissionsIT` was compiled but not executed because Docker is not installed on this machine; actual MySQL migration/index behavior remains environment-blocked here.

The implementation was initially verified locally and publication was intentionally held. It was
later committed and pushed to `develop2` as `a275d2be` (`fix(mkt): enforce one live submission per
consultant job`).

## Resolution comment

### 2026-12-20 — Codex

Resolved after closing the read-then-insert race with a database-backed live-pair uniqueness rule,
translating the expected conflict, and passing the focused API checks. The implementation is now
published on `develop2`; the MySQL-backed test is ready for the next environment with Docker.
