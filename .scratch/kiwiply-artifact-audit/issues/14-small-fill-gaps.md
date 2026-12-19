# 2.6 Small fill gaps

Status: code-complete
Triage: ready-for-human
Type: task
Owner: Codex
Started: 2026-12-19

## Finding

The live QA record identified three separate boundaries: SmartRecruiters résumé acceptance, SmartRecruiters City autocomplete commitment, and Lever Current location autocomplete. The same record says Lever Current company remained manual. The branch already contains the runtime fixes from the earlier ATS fix passes; this point needed an evidence pass and explicit regression boundaries, not an invented employer value.

## Exact work

1. SmartRecruiters résumé: treat the file as attached only when the input FileList or the uploader's accepted-file UI proves it; deliver the uploader's input/change/drop contract and wait for delayed widget acceptance.
2. SmartRecruiters City: select a real option and require a committed post-selection signal. A typed value with an open/uncommitted list must remain a reported failure/manual gap.
3. Lever Current location: map the captured `input[name="location"]` to the saved city and use the async combo path, including a committed-option check.
4. Lever Current company: keep the field manual. There is no profile-backed current-company source in the extension contract, so the extension must not copy an invented or unsupported employer.
5. Keep manual fallback and perform a live no-submit recheck separately; fixture and unit evidence do not replace live ATS evidence.

## Evidence and implementation

- `job-autofill/src/content/adapters/base.js` contains the verified attachment result, delayed accepted-file UI observation, shadow-root handling, and committed-combo checks.
- `job-autofill/src/content/filler.js` re-reconciles profile-backed fields after asynchronous résumé parsing and reports attachment failure instead of claiming success.
- `job-autofill/src/content/adapters/lever.js` maps the captured Lever location input to `city` with `kind: "combo"`; `org` is deliberately not mapped.
- Added a SmartRecruiters change-event/accepted-row regression to `job-autofill/test/attach_file.test.js`.
- Added an explicit Lever current-company manual-boundary regression to `job-autofill/test/qa_fixes.test.js`.

## Verification

- `node test/attach_file.test.js` — passed: 15 checks.
- `node test/filler_attachment.test.js` — passed: 7 checks.
- `node test/qa_fixes.test.js` — passed: 76 checks.
- `node test/fixture_replay.test.js` — passed: 5 fixtures, 14/14 mapped fields.
- `node test/autocomplete_confidence.test.js` — passed: 28 checks.
- No real candidate data, credentials, résumé upload to an employer, or application submission was used.

## Remaining live evidence

A fresh live no-submit run is still needed to confirm the current SmartRecruiters uploader/City behavior and Lever location suggestions on the current ATS builds. If a site rejects automation, the user-facing manual fallback remains the correct outcome. Current-company remains manual until a profile source and captured live field contract are established.

The artifact's “Launch and operations” section remains ignored.

## Answer

2.6 is code-complete locally and ready to move on. The remaining live ATS run is verification only; it is not a reason to block the next code point.

## Comments

### 2026-12-19 — Codex

Ran the existing attachment, filler, QA, replay, and autocomplete suites; added only the two missing regression boundaries. No commit or push was performed.
