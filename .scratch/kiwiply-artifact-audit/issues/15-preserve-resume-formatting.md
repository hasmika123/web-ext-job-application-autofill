# 3.1 Preserve resume formatting

Status: code-complete
Triage: ready-for-human
Type: task
Owner: Codex
Started: 2026-12-19

## Finding

The resume-builder document model stores inline marks as UTF-16 offset ranges beside plain text. The marketer tailoring writer rewrites a bullet or summary line, so the old ranges cannot safely describe the new text. Before this change, changed text could retain stale `marks` metadata.

The repository's documented AI contract is to clear marks when an AI change is applied and disclose that formatting on that line will reset. This implementation now follows that contract. It does not claim to preserve formatting on a rewritten line; untouched lines retain their existing marks.

## Exact work and fix

1. Route changed bullets and summaries through one `replaceText` helper in `TailoredDoc`.
2. Replace the text and remove `marks` from the changed node so stale offsets cannot be rendered against new text.
3. Leave untouched bullets unchanged, including their existing marks.
4. Show a warning in `TailorSheet` that bold, italic, underline, and link formatting on a rewritten line will be reset.
5. Return and audit the source and final builder document versions in `MktTailorService`; uploaded sources have no builder-document version and remain `null`.
6. Keep rendered-PDF comparison as a separate verification boundary rather than claiming it from JSON tests.

## Evidence and implementation

- `docs/RESUME-BUILDER-DESIGN.md` §3.3 defines constrained inline marks and explicitly documents that an applied AI change clears that text's marks and warns that formatting will reset.
- `api/src/main/java/com/dossier/api/service/ent/mkt/tailor/TailoredDoc.java` now clears marks only for rewritten summary/bullet nodes.
- `api/src/main/java/com/dossier/api/service/ent/mkt/tailor/MktTailorService.java` records `sourceDocVersion` and `finalDocVersion` in the applied response and audit detail.
- `web/src/components/ent/marketer-ws/opportunities/TailorSheet.tsx` discloses the reset behavior before the user applies a kept rewrite; `web/src/lib/ent/marketer-ws/tailor.ts` parses the version fields.
- `TailoredDocTest` first reproduced the stale-mark behavior, then passed after the fix while proving untouched formatting remains.

## Verification

- `api/.\gradlew.bat test --tests com.dossier.api.service.ent.mkt.tailor.TailoredDocTest --tests com.dossier.api.service.ent.mkt.tailor.MktTailorServiceTest` passed: 7 tests.
- `npm.cmd run test:unit -w web -- src/components/ent/marketer-ws/opportunities/TailorSheet.test.tsx src/lib/ent/marketer-ws/tailor.test.ts` passed: 8 tests.
- Targeted ESLint for the changed TailorSheet and tailor files passed.
- `npm.cmd run typecheck -w web` remains blocked by generated `.next/dev/types` route declarations for `/%5Ft`; no source error from this change was reported.
- No live ATS session, real resume, or rendered-PDF comparison was used.

## Remaining evidence

The reset-and-disclose contract is code-tested. A future requirement to preserve bold, links, spacing, or layout on changed lines needs a separate rich-text rewrite design plus rendered-PDF fixtures for marks, section order, and page overflow.

The "Launch and operations" section remains intentionally ignored.

## Answer

3.1 is code-complete locally under the repository's reset-and-disclose contract. Changed lines cannot retain stale formatting ranges, untouched lines retain their marks, and source/final builder versions are recorded. Rich-format PDF rendering remains unverified.

## Comments

### 2026-12-19 — Codex

Created a red regression first, observed the stale-mark failure, then fixed the API, UI disclosure, and version metadata. Changes remain local; no commit or push was performed.
