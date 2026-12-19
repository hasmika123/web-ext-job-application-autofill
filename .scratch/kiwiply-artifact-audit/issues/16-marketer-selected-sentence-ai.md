# 3.2 Marketer-selected-sentence AI

Status: code-complete
Triage: ready-for-human
Type: task
Owner: Codex
Started: 2026-12-19

## Finding

The artifact point was a real code gap in the Resume Builder act-for path. Before this change, `ActForBuilderGate` explicitly rejected every AI route and the act-for builder capabilities returned `ai=false`. The repository already had the checked proposal engine, consultant licence lookup, AI budget/consent/truth checks, content-hash stale protection, and `CONTENT_CHANGED` approval-reopen listener, but those safeguards were not reachable from marketer act-for editing.

## Exact work and fix

1. Permit only selected-line rewrite and proposal review in act-for mode:
   - `POST /api/profile/resumes/{resumeId}/ai/rewrite`
   - `GET /api/profile/resumes/{resumeId}/ai/proposals`
   - global proposal `apply` and `dismiss`, after binding the proposal to the named consultant resume and acting marketer.
2. Keep summary, suggestions, tailoring, sharing, delete/archive, original-file, checkpoint, restore, and rename routes blocked in act-for mode.
3. Reuse the existing owner-scoped AI service so the consultant account supplies the live licence, AI budget, consent, prompt, model call, truth checks, and stored proposal. The marketer remains the audit actor through `ResumeActAs`.
4. Persist proposal provenance: actor login, beneficiary login, source document version, prompt id/version, and explicit `before`/`after` text in the checked result. Applying a proposal now refuses both content-hash and source-version drift.
5. Add marketer AI proposal/apply/dismiss audit actions. The existing `ResumeDocEvent.CONTENT_CHANGED` listener still moves an approved organization resume back to pending approval after an apply; no submission action is added.
6. Expose only selected-line AI in the builder UI for act-for sessions. The UI hides suggestions, job match, and tailoring, and tags the global proposal review calls with the act-for header so the backend gate can authorize them.

## Evidence and implementation

- `api/src/main/java/com/dossier/api/service/ent/mkt/resumes/ActForBuilderGate.java` now has the narrow route allow-list and verifies global proposals belong to the owner, exact linked resume, `rewrite` task, and current marketer actor.
- `api/src/main/java/com/dossier/api/service/ent/resumes/OrgResumePolicy.java` reads the consultant account's live enterprise licence during act-for mode and exposes only `ai=true`, `tailor=false` to the builder capability response. `requireAiLicensed` still fails with `FEATURE_NOT_LICENSED` without the allowed licence.
- `api/src/main/java/com/dossier/api/service/ai/engines/ResumeAiService.java` already charges `currentUser()` (the consultant while `ResumeActAs` is open), checks consent/budget/provider/truth, stores the proposal, and applies only stored refs/text. This change adds act-for provenance, audit calls, source-version stale rejection, and act-for proposal filtering.
- `api/src/main/java/com/dossier/api/domain/ResumeAiProposal.java` and `api/src/main/resources/config/liquibase/changelog/20261211010000_resume_ai_act_for.xml` add the provenance columns; the migration is included from `master.xml`.
- `web/src/components/app-v3/resume-builder/ResumeEditor.tsx` keeps only the rewrite affordance active for marketer act-for; `builderEnv.tsx` tags the two global review calls; `builderEnv.test.tsx` covers the same-origin route boundary.
- `OrgResumeLinkService` already listens to `CONTENT_CHANGED` and clears an approved pin / reopens consultant approval when a marketer changes the linked builder document. That existing behavior is the approval lifecycle used by this point.

## Verification

- `api/.\gradlew.bat test --tests com.dossier.api.service.ent.mkt.resumes.ActForBuilderGateTest --tests com.dossier.api.service.ai.engines.ResumeAiServiceTest` passed after the red route regression: BUILD SUCCESSFUL.
- The focused backend tests cover the allow-list, act-for capability, global proposal owner/resume/actor binding, proposal provenance, explicit `after`, and source-version stale refusal.
- `npm.cmd run test:unit -- --run src/app/api/resumes/ai.routes.test.ts src/components/app-v3/resume-builder/builderEnv.test.tsx` passed: 22 tests.
- `npm.cmd run test:unit -- --run src/components/app-v3/resume-builder/builderEnv.test.tsx src/components/app-v3/resume-builder/ResumeEditor.ai.test.tsx` passed: 26 tests.
- `git diff --check` reported no whitespace errors in the point-3.2 changes.

## Remaining evidence

This is code-complete locally, not a live-tenant proof. A real organization-host session is still required to verify the consultant has the intended licence and budget, the configured AI provider returns a checked proposal, the marketer sees only the selected-line control, the apply event reopens the linked resume for consultant approval, and a pending resume cannot be used for submission. No production database, AI provider, or submission was used here.

The entire artifact section “Launch and operations” remains intentionally ignored.

## Answer

3.2 is code-complete locally for the narrow selected-line act-for flow. The backend and UI now enforce the exact actor/beneficiary/resume boundary, use the existing AI safety and budget gates, persist provenance, audit the action, and keep consultant approval in the path. Live tenant/provider/submission verification remains pending.

## Comments

### 2026-12-19 — Codex

Created a red regression for the rejected act-for rewrite route, implemented the narrow route and proposal binding, then reran focused backend and web tests successfully. Changes remain local; no commit or push was performed.
