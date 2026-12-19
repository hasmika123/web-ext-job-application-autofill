# 2.4 Expand real-form corpus, regression coverage, and alerting

Status: claimed
Triage: ready-for-human
Type: task
Owner: Codex
Started: 2026-12-19

## Finding

Point 2.4 was partially implemented before this pass, but its evidence chain had three concrete gaps. The extension had a scrubbed fixture replay harness and the API had a nightly count-only quality watch, yet the new Jobvite rendered contract was outside the shared replay manifest, a Jobvite quality alert pointed at a non-existent generic directory, and CI did not retain the replay report when the extension job failed. The quality watch publishes an in-app admin notice only; its payload explicitly sets `emailWorthy` to `false`, so there is no evidence-backed external email alert.

There is also no authorized credentialed environment or agreed external alert destination for a scheduled live smoke job. A fixture-green result therefore cannot be treated as live-form coverage.

## Exact work

1. Keep one scrubbed, reviewed HTML + expectation sidecar per supported form contract and include every sidecar in the shared replay manifest.
2. Make each quality alert point to a real, scrubbed fixture or to an explicit missing-fixture state. Do not emit a path that does not exist.
3. Retain the structured replay report from CI when the extension job fails so a maintainer can inspect the failing fixture and mapped fields.
4. Define the live-smoke credentials, ATS terms, schedule, no-submit guard, and external alert destination before implementing a scheduled network job or email delivery.
5. Prove any future external alert with a controlled failure and record its delivery result separately from in-app admin notifications.

## Implementation in this pass

- Added `job-autofill/test/fixtures/jobvite-apply.expect.json` and registered the existing scrubbed Jobvite form in `.fixture-replay.json`.
- Extended the replay persona with synthetic work-authorization and EEO values needed by the captured contract; removed radio `value` attributes that violated the existing scrubber's no-form-values rule.
- Added a focused `FillQualityWatchTest` assertion and mapped Jobvite alerts to `test/fixtures/jobvite-apply.html`.
- Added a failure-only `actions/upload-artifact` step to `.github/workflows/ci.yml` for `job-autofill/.output/fixture-report.json`.
- Updated the fixture README and QA notes to describe the five-fixture corpus and its no-submit boundary.

## Evidence checked

- `job-autofill/test/fixture_replay.test.js` runs the real matcher/filler against every manifest entry, checks scrub safety, required gaps, and submit guards, and writes `.output/fixture-report.json`.
- `job-autofill/test/fixtures/.fixture-replay.json` now lists five fixtures, including the scrubbed Jobvite application contract.
- `FillQualityWatch` compares seven complete days with the preceding 28 days, applies a sample floor and drop threshold, rolls up count-only telemetry, and publishes a deduplicated in-app admin notice.
- `FillQualityWatch` passes `emailWorthy=false` to `NotificationService`; the source therefore does not prove external email delivery for this alert.
- `.github/workflows/ci.yml` runs the extension replay suite but previously had no artifact upload for its report and no scheduled live ATS smoke job.

## Verification

- `node test/fixture_replay.test.js` — passed: 5 fixtures, 14/14 mapped, 0 failures.
- `.\gradlew.bat test --tests com.dossier.api.service.FillQualityWatchTest --no-daemon` — passed: `BUILD SUCCESSFUL`.
- `npm.cmd test --workspace job-autofill` — passed: all extension suites green, including 5-fixture replay, 8 Jobvite checks, 92 no-submit checks, and 41 ATS capture checks.
- `npm.cmd run typecheck --workspace job-autofill` — passed.
- `npm.cmd run build --workspace job-autofill` — passed; production output is `job-autofill/.output/chrome-mv3`.

## Safety boundary

No credentials, real candidate data, resume upload, CAPTCHA bypass, application submission, or external notification was used. The artifact's entire “Launch and operations” section remains ignored.

## Answer

The local, evidence-backed 2.4 slice is implemented: the captured Jobvite contract is now in the shared replay corpus, the alert points to the correct fixture, and CI will retain the replay report on extension-job failure. Point 2.4 is not fully closed because the remaining live smoke and external email requirements need an agreed environment and alert channel; they are explicitly left open rather than guessed.

## Comments

### 2026-12-19 — Codex

Ticket created and claimed. The pre-fix replay and alert-path checks were red; after the fixes the focused replay and API regression checks passed. No commit or push was performed.

### 2026-12-19 — final local gates

Full extension tests, typecheck, and production Chrome MV3 build passed. The ticket remains open only for the unimplemented live smoke and external-alert decisions.
