# 6.3 Marketing Manager: journey tests

Status: resolved
Triage: ready-for-human
Type: task
Owner: Codex
Started: 2026-12-21

Artifact point: 6.3
Artifact title: Marketing Manager: journey tests
Repository-only dependencies: none; repository `X6.3` is not this artifact point.

## Finding

The artifact's 6.3 finding is valid. The current Marketing Manager coverage has component tests for Home, Team and the manager dropdowns, but no browser journey that opens a pending approval request, reviews it, approves it, and verifies the resulting decision history.

## Exact work

1. Add a Playwright journey at the existing browser-test seam for the Marketing Manager workspace.
2. Sign in as the seeded Marketing Manager, open the Approvals page, and verify a pending request is visible with its request details.
3. Approve that request with a decision note, then verify it leaves the pending queue and appears as APPROVED in the decided history.
4. Run the focused journey and the relevant static checks; document any real-stack verification that remains unavailable locally.

## Evidence checked

- Claude artifact point 6.3: `Marketing Manager: journey tests`; status `PARTIAL`; its finding says only Home, Team and dropdowns have component tests and there is no end-to-end “approve a request” test.
- `web/src/components/ent/mgmt-ws/approvals/ApprovalsPage.tsx`: the public browser flow is already implemented: pending list, detail sheet, decision note, approve action, reload, and decided history.
- `web/src/lib/ent/mgmt-ws/api.ts`: the page calls the organization-scoped approvals list and approve interfaces through the existing BFF.
- `web/scripts/mock-mgmt.mjs`: the demo adapter provides pending requests and a stateful approve route, so the browser journey can exercise the UI without inventing a fixture contract.
- Existing component tests: `HomePage.test.tsx`, `TeamPage.test.tsx`, and `ManagerDropdowns.test.tsx`; no Marketing Manager approval journey file existed before this ticket.

## Verification

- Added `web/e2e/journeys/marketing-manager-approvals.spec.ts` at the existing Playwright browser seam.
- The journey signs in as Sarah Chen, opens Marketing Manager → Approvals, opens a pending opportunity-assignment request, enters a decision note, approves it, verifies the pending queue drops from two to one, switches to Decision history, verifies the request is APPROVED, and verifies the deciding manager in the detail sheet.
- Focused Chrome run passed: `npm.cmd run test:e2e -w web -- e2e/journeys/marketing-manager-approvals.spec.ts --project=chromium --config=playwright.config.ts` with `PW_CHANNEL=chrome` — **3 passed** (two setup tests plus the new journey).
- Changed-file ESLint passed: `npm.cmd run lint -w web -- e2e/journeys/marketing-manager-approvals.spec.ts`.
- No production code was changed; the existing page, BFF and mock adapter were sufficient for the missing browser coverage.
- `npm.cmd run typecheck -w web` remains red on pre-existing generated Next route-type conflicts under `web/.next/types/validator.ts` and the dynamic workspace layout; the errors do not reference the new journey.

## Remaining verification boundary

The mock-backed Playwright journey verifies the browser interface and state transition. A real Spring/MySQL journey remains separately dependent on a running seeded stack and is not claimed from the mock run alone. No commit or push has been made.

## Comments

### 2026-12-21 — Codex

Claimed after confirming the exact artifact card and the existing approval implementation. The repository-only `X6.3` ticket is excluded by the artifact numbering guardrail.

### 2026-12-21 — Codex

Resolved locally with the missing browser journey and focused Chrome/lint evidence. The typecheck limitation is unrelated generated Next output; real Spring/MySQL verification remains open.
