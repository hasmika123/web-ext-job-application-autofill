# 6.1 The admin chooses what each marketer sees

Status: resolved
Triage: ready-for-agent
Type: task
Owner: Codex
Started: 2026-12-20

## Finding

The artifact's 6.1 finding is valid. The current Marketing workspace authorizes a marketer by active consultant assignment, then the existing `MarketerAccess` seam allows every area passed by its callers. There is no persisted per-assignment visibility selection, no admin editor for those selections, and no consultant notice when the selection changes.

## Exact work

1. Add an organization-scoped visibility model for each active marketer assignment, with the documented standard defaults: profile/contact, resumes, applications, interviews, and submissions enabled; placement/client, timesheets, and documents disabled.
2. Make the existing `MarketerAccess` gate enforce the selected areas while preserving organization-scope admin access and generic 404 behavior for hidden consultant data.
3. Expose a manager/admin read and update contract for one assignment, validate the area keys and assignment ownership, audit changes, and make changes effective immediately.
4. Add the assignment-board UI using its existing components and theme, including the access editor and the current selection.
5. Add focused unit/API/UI coverage for defaults, custom selections, hidden areas, admin bypass, invalid assignments/keys, audit, and immediate effect. Add a consultant in-app notice only through an existing notification seam if the repository has a source-backed contract for it.

## Evidence

- Artifact point 6.1: “Today an assigned marketer sees all of a consultant's work (O5). The owner's decision O6 lets the admin untick areas per assignment (resumes, applications, interviews, placement, timesheets, documents). Not built.”
- `docs/enterprise-v2/19b-marketer-visibility-per-assignment.md`: defines O6, the area keys/defaults, immediate effect, generic 404, audit, and the assignment-board editor.
- `api/src/main/java/com/dossier/api/service/ent/mkt/MarketerAccess.java`: current O5 seam returns true for every area reached by an assigned caller and explicitly says O6 is not built.
- `api/src/main/java/com/dossier/api/service/ent/mkt/MktScope.java`: current caller scope contains active assigned consultant IDs but no visibility selection.
- `api/src/main/java/com/dossier/api/domain/ent/talent/MarketerAssignment.java`: authoritative assignment row currently has no visibility field or child relation.
- `api/src/main/java/com/dossier/api/web/rest/ent/OrgMarketingAssignmentsResource.java` and `MarketingAssignmentsPage.tsx`: current assignment-board API/UI has no visibility editor.

## Verification

- Added `org_assignment_visibility` with one tenant-scoped decision per assignment/area and an additive seed for existing assignments.
- Added the standard default setting and the `MarketerAccess` area gate. Organization-scope callers retain the admin bypass; hidden marketer reads and writes use the generic not-found response; profile/assignment identity remains available.
- Added manager/admin GET and PUT visibility endpoints with assignment ownership checks, key validation, immediate persistence, HIGH-risk audit, and the existing consultant notification seam.
- Added the assignment-board “Edit access” dialog, the assign-sheet standard-access panel, per-consultant “Customize” overrides, selection summary, fixed profile/assignment identity row, and a 27-test UI regression covering open/edit/save behavior.
- API focused tests passed, including `MarketerAccessTest`, `MktScopeTest`, and `MarketingSettingsScheduleTest`.
- Broader Marketing service tests passed: 580 tests, including existing mkt and marketing service packages.
- Web typecheck, changed-file ESLint, and `MarketingAssignmentsPage.test.tsx` passed (27 tests).

## Remaining verification

Run the MySQL/Testcontainers integration suite when Docker is available to exercise the Liquibase migration, repository constraints, tenant isolation, and the endpoint contract against a real database. Browser/manual verification should also confirm the access dialog and hidden navigation against a running local API.

## Comments

### 2026-12-20 — Codex

Resolved locally on `develop2`; no commit or push has been made. The implementation is ready for manual/browser and database integration verification.
