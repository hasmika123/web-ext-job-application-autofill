# 5.3 Clean job data

Status: resolved
Triage: ready-for-human
Type: task
Owner: Codex
Started: 2026-12-20

## Finding

The artifact's 5.3 finding is valid for the current job-ingestion implementation:

- rows were deleted by publication age, with a seven-day default;
- salary and seniority were not persisted on job_posting;
- a successful read had no full-board reconciliation, so a job disappearing from its board was
  not represented as an expiry;
- agency, short-description, and same-board repost quality signals were not stored or used by
  the matching gate.

The existing dedupe key is not a raw-string comparison: JobIngestService.dedupKey lowercases,
normalizes punctuation and whitespace, then hashes company, title, and location. The documented
contract uses that normalized key with a 14-day cross-source window and a 30-day same-board
repost window; it does not require an unspecified fuzzy threshold or a separate occurrence table.

## Exact work

1. Persist deterministic enrichment during ingestion:
   - parse explicit currency/rate ranges into salary_min, salary_max, salary_currency, and
     salary_period;
   - derive the existing MatchPreferences.Seniority level from the title;
   - set apply_ats, last_seen_at, and CSV quality_flags;
   - flag AGENCY from the source flag or documented title patterns and NO_DESCRIPTION for
     descriptions shorter than 200 characters.
2. Reconcile the board snapshot:
   - real board clients return every visible external id, not only the fresh 48-hour subset;
   - a successful read clears expiry for seen rows and marks missing rows expired_at = now;
   - empty successful boards expire all rows for that source;
   - rows are hard-deleted only after both publication and expiry are outside the 30-day retention
     window;
   - expired rows are excluded from search and daily matching while retained details remain
     available to the existing detail/tracker paths.
3. Detect same-board reposts within 30 days, retain the original canonical row, add
   STALE_REPOST, and keep that row out of matching.
4. Store source kind and agency columns with safe defaults for existing ATS rows, expose the
   agency classification to admins, and audit the classification change.
5. Store a recent cross-source duplicate as DUPLICATE_OF:<canonical-id>, hide it from search and
   matching, and let an ATS posting win over an aggregator row. Keys outside the 14-day window
   are separate postings; same-board keys inside 30 days remain the original row with
   STALE_REPOST.

## Evidence

- Artifact point 5.3: “Jobs are removed 7 days after publishing, not when they close; duplicates
  match only on an exact hash; no salary or seniority stored; no agency or repost filters.”
- docs/design/user/job-search-matching.md:56-81: salary/seniority/quality/ATS fields, source
  kind/agency, and the 30-day expiry lifecycle.
- docs/design/user/job-search-matching.md:106-127: the documented enrichment and quality gates,
  including NO_DESCRIPTION, AGENCY, STALE_REPOST, and missing-row expiry.
- docs/enterprise-v2/50-job-architecture-assessment.md:20-21: current-state verification of
  Greenhouse/Lever/Ashby, 48-hour freshness, seven-day deletion, and first-wins deduplication.
- api/src/main/java/com/dossier/api/service/jobs/JobIngestService.java: ingestion, snapshot
  reconciliation, enrichment, repost flagging, and retention call.
- api/src/main/resources/config/liquibase/changelog/20261220020000_job_data_quality.xml:
  additive schema for the new source/posting columns and expiry index.
- api/src/main/java/com/dossier/api/repository/JobPostingRepository.java: canonical duplicate
  lookup, expiry reconciliation, and 30-day purge query.
- api/src/main/java/com/dossier/api/web/rest/AdminJobSourceResource.java and
  JobSourceService.java: audited agency classification.

## Verification

- Passed focused Gradle tests:
  JobPostingQualityTest, JobPrefilterTest, JobIngestServiceTest,
  JobBoardParsersTest, JobBoardUrlsTest, and JobSourceServiceTest.
- Passed the full API unit suite with api\gradlew.bat test.
- Passed XML parsing for the new changelog and master.xml.
- integrationTest --tests com.dossier.api.web.rest.JobSearchResourceIT was attempted but could
  not load the application context. After removing the malformed PATH entry for that process,
  Testcontainers reported that no valid Docker environment was available. This is an environment
  blocker, not a 5.3 assertion failure.

## Remaining verification

Run the MySQL/Testcontainers integration suite when Docker is available. The production code and
focused/full unit suites now cover the documented 5.3 behavior.

## Comments

### 2026-12-20 — Codex

Completed the source-backed clean-data work locally on develop2; no commit or push was made for
5.3.
