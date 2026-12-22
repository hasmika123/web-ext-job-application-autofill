# 37 — Organization terms and data processing agreement

Status: claimed
Triage: needs-info
Type: task
Owner: Codex
Started: 2026-12-22

Artifact point: 6.8
Artifact title: Organization terms and data processing agreement
Repository-only dependencies: `AdminOrgResource` → `AdminOrgService.create`, `AdminOrgDTOs.CreateRequest`, the existing personal `TermsAcceptanceService`/`terms_acceptance` model, and the Organizations create dialog. These are implementation dependencies only; they are not separate artifact points.

## Finding

The artifact's 6.8 finding is valid: organization creation currently has no acceptance step. The codebase already records versioned personal terms/privacy acceptance, but it does not record an organization-level terms or DPA acceptance.

## Exact work

After the legal text and acceptance timing are approved:

1. Define the versioned organization terms and DPA documents and their canonical links or rendered text.
2. Add an organization-scoped acceptance record containing the accepting actor, organization, document/version evidence, and acceptance timestamp.
3. Add the acceptance step at the approved lifecycle point: organization creation or the owner's first sign-in.
4. Show the accepted organization agreement version in the platform-admin organization view.
5. Cover missing acceptance, current-version acceptance, repeat/idempotent acceptance, tenant isolation, and the admin UI/API contract with focused tests.

## Evidence checked

- Claude artifact point 6.8: **Organization terms and data processing agreement**, status **OPEN**, size **S**; the exact remaining gap is: “No acceptance step when an organization is created.”
- The artifact's Decision 11 says organization terms and DPA text are needed before this card can start.
- `docs/HANDOFF-REMAINING-GAPS.md` section A8 says organization creation records no terms, personal accounts use `TermsAcceptanceService`, and the build needs a versioned organization-level acceptance; it explicitly lists the legal text and the acceptance timing as required inputs.
- `AdminOrgResource` `POST /api/admin/orgs` calls `AdminOrgService.create` with `AdminOrgDTOs.CreateRequest`, which currently has no agreement fields.
- `AdminOrgService.create` creates the organization, subdomain, owner account and membership, then records only the organization-create audit event; it does not call a terms/DPA acceptance service.
- `TermsAcceptanceService` and `terms_acceptance` are user-scoped and only support `TERMS` and `PRIVACY`, so reusing them without a model change would misrepresent an organization agreement.
- `CreateOrganizationDialog.tsx` has no terms/DPA display or acknowledgement control.

## Current disposition

No production code is changed for 6.8. Implementing a guessed agreement body, version, acceptance actor, or lifecycle point would contradict the repository's documented blocker and could create a false legal record. This ticket is ready to resume as soon as the owner provides the legal text/links and chooses whether acceptance happens during admin creation or at the owner's first sign-in.

## Comments

### 2026-12-22 — Codex

Claimed after re-reading the exact artifact card and tracing the live organization-creation and personal-terms paths. Marked `needs-info`; no code was changed because the required legal text and acceptance timing are not present in the artifact or repository.
