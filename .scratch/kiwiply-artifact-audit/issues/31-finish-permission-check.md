# 6.2 Finish the permission check

Status: in-progress
Triage: ready-for-agent
Type: task
Owner: Codex
Started: 2026-12-20

## Finding

The artifact's 6.2 finding is valid. `AuthorizationService` implements steps 1–5 and 9 of the documented eleven-step authorization order, but steps 6–8, 10, and 11 are only an extension-point loop. No production `AuthzStep` implementation is registered, so the central service does not yet perform module availability, beneficiary feature licensing, allowance reservation, consent, or subscription-state checks.

This cannot be safely closed by adding a local hard-coded check. The repository's own design separates these checks into the X5.6/X5.7/X5.11/X7.6 contracts, and the current branch records those stories as not started. X5.6 also depends on the X4.7 assignment foundation for its step-9 contract.

## Exact work required

1. Complete the X5.7 usage ledger contract: generic reservation, idempotency, allowance resolution, period handling, release/commit, and reservation identity in the decision.
2. Complete X5.11's module entitlement contract, including the feature/module mapping and `org_module_license` source used by step 6.
3. Implement X5.6's organization entitlement request/decision service over `AuthorizationService`: step 6 module, step 7 beneficiary license, step 8 reservation, step 10 consent-gate interface/default, and step 11 subscription state.
4. Complete X7.6's per-feature consent source and replace the temporary FULL-pairing-only consent implementation through the `ConsentGate` seam.
5. Add the X5.16 annotation/interceptor/commit-advice coverage separately so every feature-consuming HTTP handler actually enters the central gate.

## Evidence

- Artifact point 6.2: steps 6–8, 10, and 11 of the eleven-step authorization check have no code; the starting reference is `service/ent/authz/AuthorizationService.java`.
- `api/src/main/java/com/dossier/api/service/ent/authz/AuthorizationService.java`: steps 6–8 and 10–11 call `runHooks(...)`; the class Javadoc says those hooks are absent until X5.6/X7.6.
- `api/src/main/java/com/dossier/api/service/ent/authz/AuthzStep.java`: defines the hook interface but states that no bean is registered until the entitlement stories ship.
- `rg` over `api/src/main/java` finds no production class implementing `AuthzStep`; the only implementations are anonymous test hooks in `AuthorizationServiceTest`.
- `api/src/main/java/com/dossier/api/service/ent/pipeline/OpportunityMatchingEntitlementService.java`: performs a matching-specific license, consent, and usage flow outside the central service; it does not provide the general eleven-step gate.
- `docs/enterprise-v2/05-permission-model.md` §2 and `docs/enterprise-v2/24-entitlements.md` §3 define the missing checks and their order.
- `docs/enterprise-v2/07-backlog.md`: X5.6 depends on X5.7, X1.7, and X4.7; X5.7, X5.11, and X7.6 are separate stories.
- `docs/enterprise-v2/progress-tracker.md`: X4.7, X5.7, X5.6, X5.11, and X7.6 are marked `Not Started`.
- `TenantModules` explicitly documents that the paid module product gate does not exist until Phase 5; `FeatureDefinition` has no module-key field; no `org_module_license` domain/repository/migration exists in this checkout.

## Verification

- `OrganizationEntitlementServiceTest` covers successful reservation, module-first refusal, personal/org separation, allowance release after step 9 and step 10, and PAST_DUE after paid-through.
- `JpaOrgUsageLedgerTest` covers org-scoped event/counter creation, idempotent replay, and release accounting.
- `cd api && .\\gradlew.bat test --offline --tests '*AuthorizationServiceTest'` passed (`BUILD SUCCESSFUL`). This proves the existing X1.7 order and hook-contract regression suite remains green; it does not prove 6.2 complete.
- `cd api && .\\gradlew.bat test --offline --tests 'com.dossier.api.service.entitlement.OrganizationEntitlementServiceTest' --tests 'com.dossier.api.service.entitlement.JpaOrgUsageLedgerTest' --tests 'com.dossier.api.service.ent.authz.AuthorizationServiceTest'` passed (`BUILD SUCCESSFUL`).
- The full API unit task ran 3,935 tests and has one failure in the existing 6.1 assignment-visibility work: `SensitiveTextCoverageTest` flags `OrgMarketingAssignmentsResource#updateVisibility` because `allowedAreas[]` is not scanned or listed for review. This is recorded as a separate privacy follow-up and is not part of the 6.2 entitlement slice.
- Real completion still requires X5.11 module-license integration tests, X7.6 per-feature consent tests, integration tests against the Liquibase schema, tenant-isolation coverage, and X5.16 annotation coverage.

## Implementation status

The first X5.6 vertical slice is now implemented locally:

- `EntitlementRequest`, `EntitlementDecision`, `ReasonCode`, and `EntitlementException` provide the callable organization entitlement contract without changing the existing personal method signatures.
- `OrganizationEntitlementService.check/require/has` composes the existing authorization service, module gate, consultant license rows, usage reservation ledger, data-share consent seam, and billing mirrors in the documented order.
- `AuthorizationService.authorizeBeforeAssignment` and `authorizeAssignment` preserve the required reservation-before-assignment order and expose the step-9 release path.
- `JpaOrgUsageLedger` provides org-scoped idempotent reserve/commit/release behavior against the existing `usage_event` and `usage_counter` tables.
- The module gate uses the existing enterprise flag and fails closed if an active `ORG_MODULE` price exists without the not-yet-present X5.11 module-license source.

This ticket is not resolved yet. X5.16 still has to wire feature-consuming HTTP handlers into this boundary, X7.6 still has to replace the default FULL-pairing consent source with `org_feature_consent`, and X5.11 still has to add the live module-license source. Those are explicit remaining contracts, not assumed complete by this slice.

## Comments

### 2026-12-20 — Codex

Confirmed the artifact finding against the current `develop2` checkout and documented the exact dependency chain.

### 2026-12-20 — Codex

Implemented the first organization entitlement vertical slice locally. Focused `OrganizationEntitlementServiceTest` and the existing `AuthorizationServiceTest` pass; no commit or push was made.
