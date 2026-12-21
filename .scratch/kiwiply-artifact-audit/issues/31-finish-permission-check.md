# 6.2 Finish the permission check

Status: code-complete
Triage: ready-for-human
Type: task
Owner: Codex
Started: 2026-12-20

## Finding

The artifact's 6.2 finding was valid at the start of this work: `AuthorizationService` had the 1–5 and 9 permission/assignment checks, while its optional hook seam had no production implementations. The repository's intended design is that feature-consuming calls enter `OrganizationEntitlementService`, not that the raw permission service duplicate usage reservation and release logic.

The organization entitlement boundary is now implemented locally. `AuthorizationService` remains the reusable tenant/membership/state/permission/scope/assignment service; `OrganizationEntitlementService` composes the remaining module, license, usage, consent and subscription checks in the documented order. No duplicate `AuthzStep` beans were added because that would reserve or release the same usage from two paths.

## Exact work completed

1. Verified and wired the X5.7 usage contract: idempotency is required for consuming requests, reservations are created before assignment, and later assignment/consent/subscription refusals release a new reservation. `UsageCommitAdvice` commits successful annotated HTTP work and releases non-2xx or failed work.
2. Completed the X5.11 module contract: live `org_module_license` source, feature/module gate, FLAT and PER_ROLE quantities, module quote creation and confirmation, role-grant quote enforcement, immediate additions, and period-end reductions.
3. Completed the X5.6 organization entitlement boundary over `AuthorizationService`: module, beneficiary license, allowance reservation, assignment, consent dependencies, subscription state, stable reason codes, and request decision attributes.
4. Completed the X7.6 backend consent source: `org_feature_consent`, append-only `consent_event`, cooldown-limited `consent_request`, feature-consent APIs, share-scope API, consent-request API, offboarding cleanup, and `ConsentGate` integration. The cooldown uses the organization override when present and the registered default otherwise.
5. Completed the X5.16 HTTP wiring foundation: `@RequiresFeature`, beneficiary resolution, idempotency-header handling, interceptor entry into the central entitlement service, and automatic reservation settlement. Matching and marketer-tailoring paths remain explicit specialized checks as required by `docs/enterprise-v2/37-entitlement-hooks.md`; they were not blindly double-gated.

## Evidence

- Artifact point 6.2 names the missing steps 6–8, 10 and 11 and points to `service/ent/authz/AuthorizationService.java`.
- `api/src/main/java/com/dossier/api/service/entitlement/OrganizationEntitlementService.java` now performs the missing organization feature checks and releases reservations when step 9, consent or subscription state refuses.
- `api/src/main/java/com/dossier/api/config/OrgPermissionInterceptor.java` stores the base `AuthzDecision`, then sends `@RequiresFeature` methods through `OrganizationEntitlementService` and stores the `EntitlementDecision`.
- `api/src/main/java/com/dossier/api/service/ent/licenses/OrgModuleService.java` implements module listing, quote pricing, confirmation, PER_ROLE reconciliation and period-end quantity reduction.
- `api/src/main/java/com/dossier/api/service/entitlement/JpaConsentGate.java` reads live per-feature consent while retaining the existing FULL-pairing rule for `consent.act_for`.
- `api/src/main/java/com/dossier/api/service/entitlement/OrgFeatureConsentService.java` owns grant/revoke events, request cooldown and organization-level overrides.
- `api/src/main/java/com/dossier/api/web/rest/ent/MeOrgConsentResource.java` exposes the feature-consent, share and consent-request routes from the artifact/docs contract.
- Liquibase includes `20261220040000_ent_org_module_license.xml`, `20261220050000_org_feature_consent.xml`, `20261220060000_ent_license_quote_modules.xml`, and `20261220070000_ent_consent_workflow.xml` from `master.xml`.

## Verification

- `cd api && gradle test` passed: **3,955 tests completed successfully**.
- Focused module, consent, entitlement, interceptor, usage-advice, repository-contract, privacy-map, audit-coverage, architecture and settings tests passed.
- `git diff --check` passed; the reported LF-to-CRLF messages are Git normalization warnings, not whitespace errors.
- The focused `BillingSchemaIT` was attempted with the malformed PATH entry removed for the child process. It could not start because this machine has no valid Docker environment (`Testcontainers: Could not find a valid Docker environment`), so the new Liquibase/JPQL behavior against live MySQL remains unverified.
- No commit or push was made.

## Remaining verification boundary

- The backend code path is complete and unit-tested. Live MySQL migration, tenant-isolation integration, and real HTTP smoke verification still require Docker or an available MySQL test environment.
- X4.7 assignment data/lifecycle remains a documented dependency. The entitlement service calls the existing assignment seam and its unit tests cover the refusal/release behavior; a full assignment-backed integration run is part of the blocked integration verification.
- No web consent UI was added in this backend ticket.

## Comments

### 2026-12-20 — Codex

Confirmed the artifact finding against the `develop2` checkout and documented the dependency chain.

### 2026-12-21 — Codex

Completed the module, consent, central entitlement and annotation/settlement slices locally. The full API unit suite is green. Live schema verification is blocked only by the unavailable Docker environment; no commit or push was made.
