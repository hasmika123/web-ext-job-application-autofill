# 2.2 Re-check the live ATS after the selector fixes

Status: claimed
Triage: ready-for-human
Owner: Codex
Started: 2026-12-19

## Finding

The automated implementation boundary is green on the current `develop2` commit, but the repository does not contain a new real-form recheck after the selector fixes. The dated live matrix in `job-autofill/AUTOFILL-QA.md` is still the latest live evidence and explicitly records unresolved or gated flows. Therefore 2.2 is not fully cleared as a live-support claim.

## Exact work

1. Use the audited `develop2` build from commit `5c8e0772f1fe2c3768a8a4b40f4063ae1cab258d`.
2. Re-run no-submit checks on the real forms listed in `job-autofill/AUTOFILL-QA.md`.
3. For each reachable form, record the detected field plan, selected values, resume attachment result, every next-page transition, and confirmation that Submit/Apply/Finish was never activated.
4. Retest the known live boundaries instead of relying on replay fixtures: SmartRecruiters City/phone and résumé widget, Lever location/company questions, and Workday questions after step 1.
5. Keep account-gated, CAPTCHA-gated, or otherwise unreachable ATS flows explicitly marked as unverified; do not bypass those gates or claim support from fixtures alone.
6. Add a dated QA matrix tied to the exact build commit. Only close a live gap when the behavior is observed and read back successfully.

## Evidence checked

- `job-autofill/AUTOFILL-QA.md` records the latest no-submit matrix: Greenhouse redirected to sign-in; Workday stopped at employer-specific required questions after step 1; Lever filled 7 fields and attached the résumé but location remained unconfirmed; Ashby filled 5 fields and attached the résumé but country/GitHub remained manual; iCIMS was account-gated; SmartRecruiters still required City/phone review.
- `job-autofill/MANUAL-QA.md` requires a rebuilt unpacked extension, a supported real ATS form, a sample resume, and a no-submit stop before the employer's final action.
- `npm.cmd test --workspace job-autofill` — passed; final suites included `[resume-pinning] 7 passed`, `[prepare_batch] 220 passed`, `[no_submit] 92 passed`, and `[job_capture_ats] 41 passed`.
- `npm.cmd run typecheck --workspace job-autofill` — passed.
- `npm.cmd run build --workspace job-autofill` — passed; production output is `job-autofill/.output/chrome-mv3`.

## Safety boundary

No credentials, CAPTCHA, real candidate data, application submission, or final Apply/Submit/Finish action was used in this pass. The artifact's entire “Launch and operations” section remains ignored.

## Answer

The code/build/test side of 2.2 is verified locally on `develop2`, but live ATS re-verification remains open. There is no code fix to commit from this pass because no new live reproduction was observed. The next exact action is a manual no-submit matrix on the rebuilt extension; only reproduced live gaps should become selector or adapter changes.

## Comments

### 2026-12-19 — Codex

Ticket created and claimed. Re-ran the full extension suite, typecheck, and production Chrome MV3 build successfully. Live verification was not claimed from fixtures or from the existing dated matrix.
