# 6.3 Configure Consultant License

Status: completed-locally
Triage: ready-for-human
Type: task
Owner: Codex
Started: 2026-12-21
Completed: 2026-12-21

## Finding

The enterprise specification defines 6.3 as the organization-admin configure flow: required base licence, feature picker, server prices and allowances, dependency hints, active presets, stackable quantities, debounced authoritative quotes, expiry countdown/re-quote, and final confirmation. The source is `docs/enterprise-v2/07-backlog.md` X6.3 and `docs/enterprise-v2/28-billing-pages-ux.md` sections 3, 7 and 9.

The existing page already had the basic quote-to-confirm flow, but its catalog projection and request shape were too small for the documented configure contract.

## Implemented locally

- `api/src/main/java/com/dossier/api/service/ent/licenses/OrgLicenseCatalog.java` reads the existing seeded catalog tables for active dependencies, secondary limits and active presets.
- `OrgLicenseService.Catalog` now exposes allowance, period, unit, stackability, maximum quantity, limits, dependency hints and active presets. Prices still come from the organization contract or active catalog price; the browser does not calculate money.
- `LicenseQuoteService.Request` accepts optional quantity and commercial-dependency confirmation maps. Quantities are validated against `feature_definition` on the server, stored in the quote, included in the hash, and applied only after confirmation.
- The quote response includes quantity-aware lines, `requiresConfirmation` and `autoAdded`; commercial dependencies are refused at confirmation with `DEPENDENCY_UNCONFIRMED` rather than being silently added. Structural base dependencies are not duplicated as paid lines.
- `LicenseChangeApplier`, `LocalBillingApplier`, `OrgLicenseService.Row` and the existing compatibility constructors preserve older callers while supporting stackable quantities.
- `LicensesPage` now renders server-owned allowance/limit/dependency metadata, active presets, quantity controls for stackable features, dependency blocking, the 400 ms latest-request quote refresh, expiry countdown/re-quote, final confirmation surface, stale/expired handling and a retired-price refresh card.
- `LicensesPage.test.tsx` covers debounce/latest-response behavior, expiry refresh, final confirmation, catalog allowance rendering and stackable quantity payloads.

## Verification

- API `compileJava`: passed.
- Focused API tests (`OrgLicenseServiceTest`, `DependencyRulesTest`, `FeatureKeyRegistryTest`): passed.
- Focused web tests (`LicensesPage.test.tsx`, `QuoteSummary.test.tsx`): **10 passed**.
- Web TypeScript check: passed.
- ESLint on the changed license files: passed.
- Full web unit suite: **4,819 passed, 39 skipped, 1 failed**. The one failure is the unrelated existing `PlacementsPage.test.tsx` drawer assertion at line 385 (`data-dot=Ends`); no license test failed. The run also logs jsdom's known `navigation (except hash changes)` warning.
- `git diff --check`: passed; only existing LF/CRLF normalization warnings were emitted.

## Boundary

6.3 is code-complete locally for the documented single-consultant configure flow. The separate COMMERCIAL cost-confirmation sheet and bulk/CSV workflow are X6.13, not 6.3, and remain open by the artifact's dependency split. A real browser E2E run and Docker-backed API integration run were not performed in this turn.

## Comments

### 2026-12-21 — Codex

No commit or push was made. The checkout contains earlier work and unrelated uncommitted files, so publication remains pending explicit approval.
