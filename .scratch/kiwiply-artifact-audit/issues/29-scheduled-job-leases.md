# 5.4 Locks for the remaining scheduled jobs

Status: resolved
Triage: ready-for-agent
Type: task
Owner: Codex
Started: 2026-12-20

## Finding

The artifact's 5.4 finding is valid for the current scheduled entry points:

- job-board ingestion has only an in-process `AtomicBoolean` guard;
- the full personal matching run has only an in-process `AtomicBoolean` guard;
- the inbox poller has only an in-process `AtomicBoolean` guard.

Those guards do not coordinate two API instances, so two servers can execute the same scheduled run.

## Exact work

Use the existing database-backed `job_lease` table and `JobLeaseService` at each scheduled-run boundary:

1. Gate nightly and admin-triggered full job ingestion with a named expiring lease.
2. Gate nightly and admin-triggered full personal matching with a separate named expiring lease.
3. Gate the scheduled inbox polling round with a separate named expiring lease.
4. Keep per-user immediate matching and immediate single-inbox reads independent; a global lease must not cause one user's event to suppress another user's event.
5. Add focused tests proving a held lease skips work, an acquired lease runs work and releases, and the existing local guards/settings remain intact.

## Evidence

- Artifact point 5.4: “Job ingest, the inbox poller and the personal match scheduler have no database lease; two servers would run them twice.”
- `api/src/main/java/com/dossier/api/service/jobs/JobIngestScheduler.java`: nightly and `runNow()` call ingestion directly.
- `api/src/main/java/com/dossier/api/service/jobs/JobMatchScheduler.java`: nightly and `runNow()` call the full match run directly.
- `api/src/main/java/com/dossier/api/service/inbox/InboxPoller.java`: `poll()` uses only a process-local `AtomicBoolean`.
- `api/src/main/java/com/dossier/api/service/privacy/JobLeaseService.java`: existing atomic expiring database lease API.
- `api/src/main/resources/config/liquibase/changelog/20261117010000_privacy_retention.xml`: existing `job_lease` table.

## Verification

- Passed focused lease tests for job ingestion, full matching, inbox polling, and the shared
  `JobLeaseService`.
- Passed `api\\gradlew.bat test` for the full API unit suite.
- The unit tests verify the public scheduler boundaries: a held lease skips work, an acquired
  lease executes work, and per-user matching remains independent of the full-run lease.
- Attempted `api\\gradlew.bat integrationTest --tests com.dossier.api.service.privacy.RetentionServiceIT`
  with the malformed PATH entry removed for that process. Testcontainers failed before the
  Spring context loaded because no valid Docker environment was available.

## Remaining verification

Run the MySQL/Testcontainers integration suite when Docker is available to exercise the atomic
database update with two real connections. The current environment has no valid Docker daemon.

## Comments

### 2026-12-20 — Codex

Completed locally on `develop2`; no commit or push has been made.
