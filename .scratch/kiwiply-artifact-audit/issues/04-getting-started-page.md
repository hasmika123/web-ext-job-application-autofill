# Getting-started page

Type: task
Status: resolved
Triage: ready-for-agent
Owner: Codex
Started: 2026-12-05
Blocked by: none

## Problem

New organization users do not have a dedicated first-run walkthrough. The current connect dialog gives an install link and a Connect button, but it does not explain the complete journey from a new account to the first reviewed autofill.

## Artifact claim to verify

Point 1.4 says the product needs a tenant-safe getting-started page covering install, sign-in, connect, first fill, resume selection, and the rule that the extension never submits applications.

## Dependency decision

This issue is **not blocked by 1.3**. The page can be built and tested with the existing standard extension URL. It should accept an install URL as data so 1.3 can later supply an organization-specific unlisted store URL. The current 1.3 publication gap affects only the custom-extension link value, not the page structure or standard-extension journey.

## Evidence

- `web/src/components/ent/shell/ConnectExtensionDialog.tsx:35-42` contains only two instructions: install the extension and press Connect.
- `web/src/components/ent/shell/ConnectExtensionDialog.tsx:38` uses the global `EXT_STORE_URL`; this is the 1.3-specific link seam, not a blocker for the standard walkthrough.
- `web/src/components/ent/connect/TenantConnect.tsx:17-20` already provides the tenant-branded connection page and `tenant-connect.ts` already handles relay-first custom-extension handoff with a standard-extension fallback.
- `web/src/components/app-v3/profiles/setup/PayoffStep.tsx:27-31,90-97` has an install-extension payoff card but is the end of profile setup, not a complete tenant first-run guide.
- `job-autofill/STORE-LISTING.md:204-239` contains reviewer instructions, not an end-user onboarding walkthrough.
- The 1.4 report finding is therefore a product/onboarding gap, not a proven extension-runtime defect.

## Exact work

1. Add a tenant-safe getting-started route/page using the tenant name, logo, and theme.
2. Explain the journey in this order: install the extension, sign in to the organization, connect the extension, choose/build a profile and resume, open a supported job page, review the filled fields, and submit manually.
3. Show the no-submit rule prominently: the extension fills fields, but the user reviews and submits the application.
4. Reuse the existing connection behavior rather than creating a second token or relay flow.
5. Make the install URL injectable: use the standard global URL today and use the 1.3 organization URL when available later.
6. Add a browser journey for a new local organization user that reaches a successful connection and first-fill-ready state.

## Exact fix

Create a small onboarding module/page with an explicit `installUrl` and tenant branding inputs. Link the existing account-menu Connect action to it or provide it as the first destination before the existing connection dialog. Keep `/connect` as the actual handoff endpoint. Do not put store-publishing logic inside the page, and do not duplicate `connectFromTenant`.

## Acceptance criteria

- A new organization user can understand and complete install → sign-in → connect → first fill without reviewer-only documentation.
- The page renders the organization branding and never exposes another organization’s install URL.
- Standard extension install works now; a future organization-specific URL can be supplied without changing the page flow.
- The existing tenant relay and one-time-code handoff remain the only connection mechanism.
- The page states that the user reviews and submits applications themselves.
- A browser test covers the new-user journey through successful connection or a clear install-required state.

## Safety boundary

Do not change Chrome Web Store publication, organization extension registration, account-switching semantics from 1.5, or the artifact’s ignored “Launch and operations” section in this ticket.

## Comments

### 2026-12-05 — Codex

Ticket created and claimed. 1.4 is unblocked by 1.3; the only soft dependency is the future organization-specific install URL, which should be represented as an injectable value with the current standard URL as fallback.

### 2026-12-05 — Codex implementation

Implemented the tenant first-run guide without creating a second extension connection flow.

- Added `web/src/app/(tenant)/%5Ft/getting-started/page.tsx`, which is tenant-scoped, login-first through the existing proxy, noindexed, and passes the current tenant display name/logo plus the standard `EXT_STORE_URL` into the guide.
- Added `web/src/components/ent/getting-started/GettingStartedPage.tsx`, using the existing `LoginBackdrop`, `TenantLogo`, `tenant-sky`, `tenant-glass`, tenant CSS variables, and `@kiwiply/ui` button variants. The guide covers install, signed-in organization context, `/connect`, profile, resumes, supported opportunities, manual review, and the no-submit rule.
- Added a setup-guide link to `ConnectExtensionDialog.tsx`; `/connect` remains the only handoff endpoint.
- Added component coverage in `GettingStartedPage.test.tsx` and the existing connect-dialog test.
- Added `web/e2e/journeys/tenant-getting-started.spec.ts`, which verifies the signed-in tenant flow, tenant-safe links, and opening the real `/connect` handoff. The isolated Playwright run remains environment-blocked because the existing app on port 3000 is not the mock fixture server and the default Playwright browser is not installed; the current running app was manually inspected instead.

Verification:

- Focused Vitest: 2 files, 4 tests passed.
- Scoped ESLint: passed for the page, route, dialog, tests, and browser journey.
- Manual browser check on `acme.localhost:3000`: the page rendered Acme branding, all five steps, the standard store URL, and the no-submit note; clicking Connect reached the existing install-required connection state.
- Next production compilation reached `Compiled successfully`; the subsequent full type check is blocked by the existing `.next/dev/types` versus `.next/types` route collision (`/%5Ft` versus `/_t`) from the running/local Next environment, not by a reported 1.4 source error.
- No commit or push was made.

## Answer

1.4 is implemented and manually verified on the Acme tenant. The new `/getting-started` page uses the existing tenant branding/theme and shared UI primitives, explains install → signed-in organization → connect → profile/resume → first fill, and clearly states that the user reviews and submits applications themselves. Its Connect action leads to the existing `/connect` handoff, which showed the expected install-required state without an extension. The future organization-specific extension URL remains an injectable seam for 1.3; no store-publishing logic or duplicate connection flow was added. Focused unit tests and scoped lint pass. The isolated Playwright fixture run and full typecheck remain environment-blocked by the local server/browser/cache conditions documented above. No commit or push was made.

### 2026-12-05 — Codex — compact UI refinement

Reduced the getting-started card width and typography, tightened spacing, and changed the desktop checklist to a two-column layout for steps 1–4 with step 5 full-width. The Chrome check now shows the whole guide and safety note with substantially less scrolling. Focused Vitest remains 4/4 passing and scoped ESLint passes.
