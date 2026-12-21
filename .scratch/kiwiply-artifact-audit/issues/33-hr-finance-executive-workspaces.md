# 6.4 HR, Finance and Executive workspaces

Status: deferred
Triage: ready-for-human
Type: task
Owner: Codex
Started: 2026-12-21

Artifact point: 6.4
Artifact title: HR, Finance and Executive workspaces
Repository-only dependencies: none; repository `X6.*` IDs are not this artifact point.

## Finding

The artifact's 6.4 finding is valid, but it is intentionally deferred. The artifact marks HR, Finance and Executive as open work, while Decision 8 says to defer all three. The current repository therefore has the workspace menus, seeded data foundations and honest placeholders, not the product pages.

## Exact work when the deferral is lifted

1. Build the HR workspace pages over the existing `hr_*` foundation, preserving the record-only rule and never collecting identity documents, DOB, SSN, bank or tax identifiers.
2. Build the Finance workspace pages over the existing `finance_*` foundation, preserving record-only money verbs; Kiwiply must never move money.
3. Build the Executive counts-only dashboard and reports with the documented k-anonymity floor.
4. Add the corresponding API, BFF, UI, isolation, privacy and browser coverage before claiming those workspaces complete.

## Current disposition

No implementation is authorized for this point under the artifact's Decision 8. The correct current behavior is the existing honest placeholder; building these pages now would contradict the documented deferral and expand the scope beyond the artifact decision.

## Evidence checked

- Claude artifact point 6.4: `HR, Finance and Executive workspaces`; status `OPEN`; tables/seed exist, pages are “on the way”, and Decision 8 defers all three.
- `api/src/main/resources/config/ent/workspaces.json`: HR, Finance and Executive workspace menus and permissions are defined, including their future page paths.
- `web/src/app/(tenant)/%5Ft/w/[workspace]/[[...slug]]/page.tsx`: listed pages without a real registry/folder return `ComingSoon` rather than a 404.
- `web/src/app/(tenant)/%5Ft/w`: no HR, Finance or Executive page folders exist.
- `docs/enterprise-v2/deferred/org-admin-pages.md`: the HR/Finance/Executive designs are explicitly marked `Status: design`, built on the seeded ops foundation, with future API/UI/test work listed.
- `docs/enterprise-v2/qa/stories/platform.md`: PLT-47 (HR), PLT-48 (Finance) and PLT-50 (Executive) remain `NOT-BUILT`; current stories assert honest placeholders.
- `web/e2e/stories/platform/other-workspaces.story.ts`: existing browser stories verify the placeholder behavior and the already-built shared pages.

## Verification

- Confirmed the workspace definitions and placeholder route by source inspection.
- Confirmed there are no HR, Finance or Executive page folders in the tenant route tree.
- No production code changed for 6.4.

## Remaining verification boundary

6.4 remains unfinished product work and should not be reported as completed. Reopen it only after the owner changes the artifact's Decision 8 or explicitly authorizes the deferred workspace wave.

## Comments

### 2026-12-21 — Codex

Recorded the point as deferred after checking the artifact and the current route/data foundations. This is not the repository-only X6.3/X6.4 backlog.
