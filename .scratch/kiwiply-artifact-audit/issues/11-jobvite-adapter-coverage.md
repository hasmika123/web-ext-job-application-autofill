# 2.3 Add evidence-backed ATS adapter coverage: Jobvite

Status: claimed
Triage: ready-for-human
Type: research
Owner: Codex
Started: 2026-12-19

## Finding

Jobvite is the first viable 2.3 candidate. The latest QA notes say its public application was reachable without login or CAPTCHA, the generic matcher filled core name/city controls, and the résumé attachment was accepted. However, the repository has no Jobvite-specific fill adapter or scrubbed Jobvite application fixture; Jobvite currently runs through the generic adapter.

The public Jobvite demo application is dynamically rendered. Its static response exposes only the consent selector and a submit button; after the approved `USA` consent selection, the rendered form exposes stable W3C `autocomplete` tokens, fieldset legends, standard selects/radios, and a first attachment input. The `viewFieldEId`/`jv-field-*` IDs are generated tokens, so they are not used as selectors.

## Exact work

1. Capture the rendered DOM of one public Jobvite application form, using the synthetic QA persona and stopping before any final action.
2. Record the actual host/frame boundary, stable field attributes, resume input/widget behavior, custom dropdown/radio behavior, required-field indicators, and the next/submit control.
3. Scrub the capture and add a replay fixture containing no employer-private markup, credentials, candidate PII, or live posting identifiers that are not needed for the interaction contract.
4. Compare the captured contract with the generic matcher. Add `src/content/adapters/jobvite.js` only if the real form has stable Jobvite-specific behavior that generic matching cannot safely cover; do not create selectors from the generated `viewFieldEId` values alone.
5. Add adapter, attachment, no-submit, and replay tests for every behavior that is actually captured.
6. Perform a live no-submit read-back on the same form and leave account-gated or tenant-specific fields explicitly manual.

## Evidence checked

- `job-autofill/AUTOFILL-QA.md:153` records the prior public Jobvite spot check: core name/city filled, résumé accepted, Canada-specific Province left conditional, Work Status left manual, and no final action activated.
- `job-autofill/AUTOFILL-QA.md:138` classifies Jobvite as generic-only; `job-autofill/src/content/adapters` has dedicated fill adapters for Greenhouse, Lever, Ashby, Workable, Indeed, and Workday, but no `jobvite.js`.
- The public Jobvite application URL `https://jobs.jobvite.com/cs-demo/job/oB4Gcfwh/apply` returned an Angular-rendered shell. Its static HTML contained the consent select and submit button; field definitions were provided in `applyFields` JSON with generated `viewFieldEId` values.
- A read-only headless render confirmed the first page has no iframe and exposes only a form with action `/cs-demo/job/oB4Gcfwh/apply`, label `Location of Residence and Language:`, select `#jv-country-select`, and a submit button. After selecting `USA` and submitting only that gate, the rendered form exposed `autocomplete="given-name"`, `family-name`, `email`, and `tel`; `<fieldset><legend>` radio groups; EEO selects; three hidden attachment inputs with `file-input-0` first; and a final `Send Application` submit button.
- Jobvite's official [career-site feature documentation](https://careers.jobvite.com/careersite/features.html) confirms the standard form fields are First Name, Last Name, Email, and Resume, with employer-defined custom fields. Its [apply-page integration documentation](https://careers.jobvite.com/careersite/job_feed_api.html) documents the `/job/<id>/apply` URL contract.

## Safety boundary

Only public page structure was inspected. No credentials, synthetic candidate values, resume upload, CAPTCHA, or application submission was used for this investigation. The artifact's entire “Launch and operations” section remains ignored.

## Answer

The first Jobvite coverage slice is implemented as evidence-backed generic replay coverage, not a redundant dedicated adapter. The generic engine maps the captured contact autocomplete tokens, EEO select label, and radio-group legend; its file picker selects the first Jobvite attachment input, and the planned items never include the final `Send Application` button. Live resume attachment/read-back is still unverified and remains a 2.2-style manual follow-up.

## Comments

### 2026-12-19 — Codex

Ticket created and claimed. Jobvite was selected over iCIMS/Taleo because the existing QA record says its public form was reachable; iCIMS and Taleo are gated, and the tested BambooHR page is Greenhouse-hosted. No guessed selectors were added.

### 2026-12-19 — Codex — rendered gate check

Inspected the public Jobvite application in a read-only headless browser. The page stopped at the location/language consent form; reaching the real application controls would require submitting that form. No consent, application, upload, or final action was submitted, so the rendered application contract remains unrecorded.

### 2026-12-19 — Codex — approved consent and replay coverage

With approval, selected only the public form's `USA` location/consent option and submitted that gate. No candidate values, resume, or application action were submitted. Captured the rendered contract, added `test/fixtures/jobvite-apply.html` and `test/jobvite.test.js`, and added the test to the extension suite. Targeted Jobvite coverage passed 8/8; the full suite, typecheck, and production build also passed. No dedicated adapter was added because the generic matcher already covers the captured stable signals.
