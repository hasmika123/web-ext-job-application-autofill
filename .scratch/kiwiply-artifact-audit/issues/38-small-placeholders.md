# 38 — Small placeholders inside real pages

Status: resolved
Triage: ready-for-agent
Type: task
Owner: Codex
Started: 2026-12-22

Artifact point: 6.9
Artifact title: Small placeholders inside real pages
Repository-only dependencies: `ShellSearch.tsx` / `shell.ts`, the existing members/consultants/clients/jobs list BFFs and `q` contracts, `tenant-metadata.ts`, and the consultant availability/marketer/placements screens. These are implementation dependencies only; they are not separate artifact points.

## Finding

The artifact card is valid, but it combines two kinds of work. Search really is page-only today and the tenant root title is still wrapped by the platform template. The remaining entries are either deliberately honest placeholders or require the artifact's Decision 9 / separate product input:

- messaging stays disabled by default;
- vacation has no approver under the safe default;
- an administrator may not reset a password after first sign-in under the safe default;
- placement milestones/resources need a write model and configured links;
- Connected tools has no enabled integration contract;
- ATS view has no defined editor behavior.

## Exact work

1. Extend the enterprise quick search to query the existing permission-gated employees, consultants, clients and jobs list endpoints when the member's menu exposes those pages. Keep page search, cap results, and route each entity to the existing list/detail URL state without adding a new data source.
2. Make the tenant root document title absolute to the organization's display name while retaining the child-page template, so a tenant home is not shown as `Kiwiply | <organization>`.
3. Leave the other six placeholders unchanged and record them as deferred/intentional until their documented owner decisions or feature contracts exist. Do not invent messaging, vacation approval, password-reset, integration, milestone, resource, or ATS behavior in this ticket.

## Evidence checked

- Claude artifact point 6.9: **Small placeholders inside real pages**, status **OPEN**, size **S**, Decision 9; the exact card lists messaging, vacation, page-name-only search, sample placement milestones, admin password reset, disabled Connected tools, tenant browser titles, and the resume editor's `ATS view`.
- `docs/HANDOFF-REMAINING-GAPS.md` C7 says search is the page-only gap and specifies employees, consultants, clients and jobs, each result permission-scoped; it separately records the password, vacation and messaging decisions/blockers and the sample placement data.
- `docs/enterprise-v2/16-ui-ux-page-inventory.md` lines 63–64 require quick search over employees, consultants, clients and jobs scoped by permission.
- `web/src/components/ent/shell/ShellSearch.tsx` currently imports only `searchPages`, says record search is unavailable, and renders page hits only.
- The existing BFF/API contracts already accept `q` for `/api/orgs/{orgId}/members`, `/consultants`, `/clients`, and `/jobs`; their existing web clients expose the corresponding typed list responses and the API remains the permission gate.
- `web/src/lib/tenant-metadata.ts` currently uses `{ template, default }`, while `docs/HANDOFF-REMAINING-GAPS.md` Q1 requires an absolute tenant title for the root and `Page · Organization` for children.
- `docs/enterprise-v2/page-consultant-availability.md` and the consultant QA story document pending vacation/sample stand-ins; `page-consultant-marketer.md`/the QA story document disabled messaging and connected tools; the resume editor currently labels ATS view as coming soon.

## Implementation completed in this slice

- `web/src/lib/ent/global-search.ts` coordinates the existing `q`-enabled members, consultants, clients and jobs list contracts, only when the member's filtered menu exposes that page. It caps each source, ranks returned labels, and preserves the existing employee `q`, consultant `c`, client `client`, and job `job` URL state.
- `web/src/components/ent/shell/ShellSearch.tsx` now combines the page hits with record hits, waits for two characters, debounces record requests, keeps keyboard/ARIA navigation, and says exactly which sources are searched.
- `web/src/lib/tenant-metadata.ts` adds `title.absolute` for the tenant display name while retaining the child-page `%s · Organization` template.
- Focused regression tests cover source fan-out, menu scoping, URL state, the two-character minimum, page search, and tenant metadata.

## Verification

- `npm run lint -w web -- <seven changed files>` — passed.
- `npm run test:unit -w web -- src/lib/ent/global-search.test.ts src/lib/tenant-metadata.test.ts src/lib/ent/shell.test.ts src/components/ent/shell/EnterpriseShell.test.tsx` — 4 files / 54 tests passed.
- `npm run typecheck -w web` — blocked by the pre-existing generated `.next/types/validator.ts` route/layout mismatch (`/_t` vs `/_t/w/[workspace]`); no 6.9 source-file diagnostic was emitted.

## Current disposition

The two source-backed code gaps are implemented locally on `develop2`. The owner accepted the artifact's safe defaults: messaging remains off, vacation has no approver, and password reset remains limited to before first sign-in. Placement milestones/resources, Connected tools, and ATS view remain intentionally deferred until their feature contracts exist. Point 6.9 is resolved for the agreed scope; no unfinished feature is being claimed as built.

## Comments

### 2026-12-22 — Codex

Claimed after re-reading the exact artifact card. Implementing only the two source-backed code gaps first; preserving the documented safe defaults and blockers for the remaining placeholders.
