# 3.8 Measured parser coverage and AI interview preparation

Status: resolved
Triage: ready-for-agent
Type: task
Owner: Codex
Started: 2026-12-19

## Finding

The artifact's 3.8 finding has three separate gaps:

1. Resume parsing has unit fixtures, but no scrubbed benchmark set that reports measured field coverage. The existing DOCX extraction adds `word/header*.xml` to Mammoth's body text, but does not add `word/footer*.xml`; Word text boxes are not an explicit extraction contract.
2. The consultant Interview Prep page is a real self-scored practice page, but it has no AI generation or feedback contract. The UI, client data module, catalog, and API all say the question sets are fixed and self-scored.
3. The repository already defines the `interview.ai_prep` feature in the catalog, but the consultant page does not use it to generate a private plan from the held job requirement and approved resume.

The artifact's “Launch and operations” section remains intentionally ignored.

## Exact work

1. Extend both browser parsing paths to read scrub-safe DOCX footers and text-box XML, deduplicate repeated parts, and retain the existing body/header behavior.
2. Add a scrubbed parser benchmark corpus with an explicit field-level coverage report and regression thresholds. The benchmark must state that synthetic coverage is not a claim of real-world accuracy.
3. Add a text-only, consultant-owned AI interview-prep plan. It must use only the consultant's next scheduled organization's requirement text and their approved/current resume document, require explicit consent, enforce the existing organization license and usage ledger, call the routed AI provider with a dedicated `prep` task, validate the closed response schema, and never expose the stored plan to marketer/admin organization reads.
4. Add the existing-theme consultant UI action and honest refusal/loading/error states. The existing self-scored practice flow remains available.

## Evidence checked

- `job-autofill/src/lib/parser.js` and `web/src/lib/resume-parse.ts` enumerate only `word/header*.xml` after calling Mammoth.
- `job-autofill/src/lib/parser-core.js` already provides `extractWordXmlText`, which can extract visible `w:p`/`w:t` content from a Word XML part without adding a DOM dependency.
- `web/src/lib/resume-parse.docx.test.ts` covers headers only; extension parser tests cover parser behavior but do not publish measured corpus coverage.
- `web/src/components/ent/consultant-ws/InterviewPrepPage.tsx` says “There is no AI scoring yet” and the practice sheet says AI feedback arrives later.
- `api/src/main/java/com/dossier/api/service/ent/consultantws/InterviewPrepService.java` records only self-scored catalog questions; `InterviewPrepCatalog` is fixed content.
- `interview.ai_prep` exists in `FeatureKeys` and catalog seed data, while `AiTask` has no `PREP` task and no interview-prep AI resource exists.
- `docs/enterprise-v2/33-interviews.md` defines the privacy, consent, entitlement, schema, and `prep` task boundary for this feature.

## Safety boundary

All parser fixtures are synthetic and scrubbed. No provider, real resume, external ATS, company research fetch, voice recording, or application submission is used. AI prep is text-only and bounded to the requirement/resume text already held by Kiwiply; it does not scrape or fetch external company information.

## Verification plan

- Focused extension parser tests, web DOCX tests, measured benchmark test, web typecheck, extension typecheck/build, and `git diff --check`.
- Focused API unit tests for prompt/schema/privacy/entitlement behavior and the dedicated `PREP` task.
- API compile/test and web tests for the consultant prep action.

## Answer

Implemented and verified on `develop2`:

- Extended both DOCX parsing paths with footer-part extraction and visible `w:txbxContent` text-box extraction while retaining body/header extraction and deduplicating repeated XML parts.
- Added three scrubbed synthetic benchmark fixtures with explicit field expectations. The benchmark passes 29/29 expectations and states plainly that this is synthetic contract coverage, not real-world parser accuracy.
- Added the consultant-only private AI plan path. It requires an upcoming own scheduled interview, an approved resume, explicit consent, the existing `interview.ai_prep` license and usage ledger, the dedicated `AiTask.PREP` route, closed JSON validation, and personal-user-only persistence with deletion-map coverage. No organization `org_id` or marketer/admin read path is added.
- Added the existing consultant-theme action and side sheet with consent, loading, refusal, provider/error, and result states. Existing self-scored practice remains unchanged and still states that AI answer scoring is not available.
- Added focused API, web, parser, and component regressions.

Evidence:

- `job-autofill`: parser core 95/95, DOCX parser 6/6, benchmark 29/29 synthetic expectations.
- `api`: `compileJava` passed; focused `InterviewPrepPlanParserTest` passed.
- `web`: focused Interview Prep/parser tests 20/20, DOCX parser test 1/1, TypeScript typecheck passed, and the production build passed. The build emitted the repository's existing dynamic-cookie notices during static-page generation; it completed successfully.
- `git diff --check` passed.

No real resume, provider account, external company research, voice recording, application submission, or “Launch and operations” work was used. Synthetic benchmark coverage is not reported as production-document accuracy.

## Resolution comment

### 2026-12-19 — Codex

Resolved after parser extraction, benchmark, private licensed AI-prep flow, UI states, focused tests, typecheck, production build, and diff validation passed. The artifact's entire “Launch and operations” section remains intentionally ignored.
