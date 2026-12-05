# Store and listing readiness

Type: task
Status: claimed
Triage: ready-for-human
Owner: Codex
Started: 2026-12-05

## Problem

The artifact says store/listing work is incomplete, but that statement mixes repository preparation with external publication state. This ticket separates what can be proved from the codebase from what requires store-dashboard evidence.

## Artifact claim to verify

Point 1.2 says the listing is only partially ready because screenshots, reviewer access, Firefox/source-archive checks, live re-verification, the pre-submit checklist, and store publication evidence may still be missing. It also claims that the public homepage CTA points to signup rather than directly to a store listing.

## Work to start

1. Inspect the prepared listing checklist and identify every item still marked incomplete.
2. Verify the configured Chrome Web Store URL and where the enterprise connect dialog uses it.
3. Verify the available Chrome, Firefox, and Edge build/package commands and whether they complete on the audited revision.
4. Check the current public CTA against the repository behavior and the live public page.
5. Separate repository-ready work from store-dashboard actions that cannot be proven without an authenticated publisher account.

## Safety boundary

Do not submit or publish a store listing, create reviewer accounts, upload screenshots, or change the public CTA without separate approval and evidence that the intended listing is live. The artifact’s entire “Launch and operations” section remains ignored.

## Acceptance criteria

- Each repository-backed readiness item has a pass/fail result with a file or command as evidence.
- Build/package gaps are reproducible, with the exact command and failure or artifact path recorded.
- The public CTA and tenant/enterprise store URL are described separately.
- External publication status is marked unverified unless a store dashboard provides direct evidence.

## Comments

### 2026-12-05 — Codex

Ticket created and claimed. Starting with local listing documentation, store URL wiring, package scripts, and current public CTA evidence. No external listing publication or public-site mutation is authorized by this ticket.

### 2026-12-05 — Codex — evidence pass

- `job-autofill/STORE-LISTING.md:274-287` still has the pre-submit items unchecked. The concrete remaining items are the manual W5 QA walk in light and dark, live ATS re-verification, five 1280x800 screenshots using the synthetic persona, a seeded reviewer account, privacy/terms legal sign-off, the Firefox source/build attachment and mammoth version, and the ordered first-upload/redeploy procedure.
- Store-link wiring is present and tested: `web/src/lib/extension-signal.ts:21-50` derives the default Chrome Web Store URL from extension ID `ejlamilajchikpbeipdkjljjgankbfii`, and `web/src/components/ent/shell/ConnectExtensionDialog.tsx:38` uses it for “Get the extension”. The focused web tests passed: 2 files, 19 tests.
- The package scripts exist in `job-autofill/package.json`: Chrome build/zip, Firefox build/zip, and the generated Firefox source archive. Current commands succeeded: `npm run build`, `npm run zip`, `npm run build:firefox`, and `npm run zip:firefox`. Artifacts were produced at `.output/dossier-job-autofill-0.75.6-chrome.zip`, `.output/dossier-job-autofill-0.75.6-firefox.zip`, and `.output/dossier-job-autofill-0.75.6-sources.zip`.
- The production manifests were checked: Chrome is version `0.75.6`, retains the stable key, and contains no localhost match; Firefox is version `0.75.6`, uses `dossier@kiwiply.com`, omits the Chrome key, and declares the required data permissions. The repository manifest-limit check passed (`name 34/45`, `description 124/132`).
- `npx web-ext lint --source-dir .output/firefox-mv3 --self-hosted` passed with 0 errors and 28 warnings. The warnings are generated/vendor `DANGEROUS_EVAL` and `UNSAFE_VAR_ASSIGNMENT` findings; they are not a clean zero-warning result and should be disclosed to the human publisher before submission.
- Current public evidence: `https://kiwiply.com/` labels the CTA “Add to Chrome — it’s free” but links it to `https://kiwiply.com/signup`. The repository README still says “From a store: not yet listed”, and the publish workflow states that the first Chrome Web Store submission must be manual. No authenticated Chrome Web Store, Firefox Add-ons, or Edge Partner Center dashboard evidence was available, so publication/approval remains unverified.

### Exact remaining work and fix

There is no code fix justified by this evidence. The correct next work is a human release checklist: complete the listed QA/screenshots/reviewer-account/privacy prerequisites, run the Firefox live smoke path, perform the first Chrome submission manually with the `key` omission rule, submit the Firefox and Edge artifacts through their respective dashboards, record the approved listing IDs, then set the web store URL/ID environment values and redeploy only after the listing is live. Keep the public CTA unchanged until that point.
