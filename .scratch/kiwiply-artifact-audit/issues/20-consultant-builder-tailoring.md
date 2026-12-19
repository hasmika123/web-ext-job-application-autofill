# 3.6 Tailoring inside the builder, for consultants

Status: resolved
Triage: ready-for-agent
Type: task
Owner: Codex
Started: 2026-12-19

## Finding

The artifact marks consultant tailoring inside Resume Builder as open because `resume-builder/panels/TailorPanel.tsx` is still a placeholder. The intended implementation is to make the builder's Tailor panel usable while preserving the existing server-side proposal, ownership, consent, and AI-license checks.

The repository already has a working personal tailoring contract: `ResumeTailorService` creates a server-checked proposal from a tracked application and applies selected changes into a new resume while leaving the source resume unchanged. The existing board `TailorDialog` exercises that contract. `MktTailorService`, however, is marketer-scoped: it requires `resumes.edit_for`, `opportunities.manage`, an assigned job, and a consultant organization account. Calling its marketer resource directly from a consultant builder would cross an authorization boundary.

## Exact work

1. Replace the builder Tailor panel placeholder with a consultant-facing panel that lists tracked applications and lets the consultant choose one.
2. Generate a server proposal through the existing profile tailoring BFF route, using the current builder resume as the source and refusing applications without a usable job description.
3. Show the server-returned before/after changes and suggestions with the same review-and-keep interaction used by the existing Tailor dialog.
4. Apply only the checked changes through the existing apply route, create a new tailored resume, and open that new resume in the builder. The original resume must remain unchanged.
5. Add focused web regression coverage for application selection, proposal review, selective save, empty/error states, and navigation to the created resume.

## Done looks like

- The consultant builder's Tailor panel is no longer a placeholder.
- A consultant can select a tracked application, review server-generated changes, deselect a change, and save a new tailored resume.
- The original resume is not overwritten; the created resume ID is opened in the existing builder environment.
- Applications with no full job description are explained and cannot be submitted for tailoring.
- The implementation reuses existing UI tokens/components and existing API authorization rather than exposing the marketer-only resource to consultants.

## Evidence checked

- Artifact section 3.6: “Tailoring inside the builder, for consultants”; `TailorPanel.tsx` is identified as the placeholder and `MktTailorService` as the reuse target.
- `web/src/components/app-v3/resume-builder/panels/TailorPanel.tsx` currently renders only `PanelPlaceholder`.
- `web/src/components/board/TailorDialog.tsx` already implements proposal review, checked changes, suggestions, and save against `/api/applications/{id}/tailor` and `/api/tailor/{proposalId}/apply`.
- `ResumeTailorService` and `ResumeTailorResource` enforce current-user ownership, tracked-application ownership, AI licensing, proposal freshness, and new-resume creation.
- `MktTailorService.context()` requires marketer scope and its resource applies on behalf of a consultant; it is not a consultant-facing endpoint.

## Safety boundary

No direct consultant access is added to the marketer-only MktTailor resource. No existing resume is overwritten, no application is submitted, and no saved-job/paste-job contract is invented here because this checkout has no corresponding consultant builder endpoint. Those broader sources remain follow-up work if required by a later acceptance decision.

## Comments

### 2026-12-19 — Codex

Claimed for implementation after verifying the artifact finding and the existing personal and marketer tailoring contracts.

## Answer

Implemented and verified on `develop2`:

- Replaced the Resume Builder Tailor placeholder with a tracked-application picker that uses the existing application list contract and the builder's existing UI components/tokens.
- Reused the existing profile tailoring BFF contract for proposal generation and apply. The panel shows server-returned before/after changes, keeps all changes selected by default, allows individual changes to be removed, and treats suggestions as optional.
- Saves only proposal refs through the existing apply route, which creates a new resume and leaves the source resume unchanged. The builder navigates to the returned new resume ID in the current personal/consultant builder environment.
- Explains missing job descriptions, empty application lists, loading/fetch failures, Pro gating, quota exhaustion, no-change responses, and save failures.
- Added focused web coverage for application loading, proposal review, selective save payloads, new-resume navigation, and the missing-description guard.

The artifact names `MktTailorService` as the reuse target, but source evidence shows that service is marketer-only (`resumes.edit_for`, `opportunities.manage`, assigned-job and consultant-account requirements). Directly exposing that resource to a consultant would violate its authorization contract. This slice therefore reuses the shared `ResumeTailorService` contract already exposed for the current user's tracked applications; it preserves the same server-side ownership, AI-license, proposal-freshness, and new-resume invariants without inventing a consultant endpoint.

Evidence:

- `web`: focused Vitest — 2 files, 104 tests passed.
- `web`: focused ESLint on the changed builder files — passed.
- `git diff --check` — passed.
- `web`: repository typecheck remains blocked by the existing generated `.next/dev/types/validator.ts` route mismatch (`/%5Ft` vs the normal route types); no generated output was changed for this ticket.

## Resolution comment

### 2026-12-19 — Codex

Resolved after the builder panel, server-contract integration, regression tests, lint, and diff checks passed. The saved-job/paste-job variants are not claimed here because this checkout has no corresponding consultant builder endpoint; they remain a separate follow-up if product acceptance requires them.
