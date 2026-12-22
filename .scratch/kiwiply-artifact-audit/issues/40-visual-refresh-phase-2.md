# 40 — Visual refresh, phase 2

Status: claimed
Triage: needs-info
Type: task
Owner: Codex
Started: 2026-12-22

Artifact point: 6.11
Artifact title: Visual refresh, phase 2

## Finding

The artifact marks 6.11 **OPEN**, size **M**, with **Decision 11**. Its exact finding is: “Phase 1 is done; the visual pass hasn't started.” The artifact's Decision 11 says that the organization terms/DPA text and the phase-2 visual direction are needed before these cards can start.

This is not a code defect that can be safely fixed from the existing UI alone. The repository's handoff independently confirms that Phase 1 (structure and content) is merged, Phase 2 has not started, and the owner's visual direction is required before code.

## Exact work when unblocked

The Phase 1 refresh document defines the Phase 2 scope as:

1. Tile and card styling.
2. Hero-band art and height.
3. Sidebar width and density.
4. Fonts and colors.
5. Dashboard donut-legend wrapping.
6. Table column widths.
7. Truncated labels in rail cards.
8. Dark theme.

The implementation must use the existing `@kiwiply/ui` tokens and primitives, while preserving the Phase 1 structure/content rules. This card is tenant-web UI work only; it does not authorize API, data-model, extension, or legal-text changes.

## Current boundary

No 6.11 source files were changed. The current dirty worktree contains the already-started 6.10 owner-activation work and unrelated agent changes, including shell/search and tenant-metadata files. Those files were not edited for 6.11.

The separate 6.8 organization-terms/DPA ticket remains separate; this ticket does not invent legal text or change acceptance behavior.

## Blocker / input required

Before implementation, the owner needs to provide or approve the Phase 2 visual direction: for example, the reference screens/tokens, typography, color treatment, hero imagery, sidebar density, dark-theme behavior, and whether existing `@kiwiply/ui` tokens are the required baseline. No visual direction was assumed from the current Phase 1 implementation.

## Evidence checked

- Claude artifact point 6.11: **Visual refresh, phase 2**, **OPEN**, **M**, Decision 11; “Phase 1 is done; the visual pass hasn't started.”
- Claude artifact Decision 11: “Organization terms and DPA text, and the phase 2 visual direction. Needed before those cards can start.”
- `docs/HANDOFF-REMAINING-GAPS.md` C8: Phase 1 structure/content is merged; Phase 2 has not started; the owner's visual direction is needed before any code.
- `docs/enterprise-v2/ui-refresh/PHASE1-STRUCTURE-AND-CONTENT.md` §10 / the Phase 2 note: lists the visual scope and requires `@kiwiply/ui` tokens/primitives while keeping Phase 1 rules.
- `git status --short --branch` and the scoped diff: no 6.11 source paths are currently modified by this work.

## Answer

6.11 is **not implemented** and is **blocked on owner visual direction**. It is recorded separately so it cannot be mixed with 6.10 or other agents' changes. Once the direction is supplied, implementation can start as an isolated UI-only ticket with its own focused tests and visual review.
