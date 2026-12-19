# 2.5 Custom-domain Prepare

Status: code-complete
Triage: ready-for-human
Type: task
Owner: Codex
Started: 2026-12-19

## Finding

The standard Kiwiply extension cannot receive a Prepare message from a customer-owned domain because its manifest does not list that domain. This is intentional: the standard build lists the Kiwiply platform/tenant origins, while the organization-branded package adds each live custom domain exactly to `externally_connectable` and to the relay content-script matches. The existing architecture and packager therefore define the correct fix as an organization-specific extension build, not a wider wildcard in the standard build.

The underlying custom-domain relay path was already present, but the repository did not have a Prepare-specific test for an exact custom domain. The web failure state also said only “Extension not detected,” which did not tell a consultant on a custom domain that the organization build is required.

## Exact work

1. Keep the standard build closed to custom domains; do not add a permissive wildcard or trust the page's host at runtime.
2. Ensure the organization package receives the live custom domains exactly in both the external-connect list and relay matches.
3. Test both Chrome's direct external message path and the relay path for an exactly-listed custom domain, including rejection of non-listed domains.
4. Tell consultants on a custom domain that the standard extension cannot connect there and that they need the organization's browser extension build; keep the one-by-one manual job-link fallback.
5. Run one real custom-domain no-submit Prepare session with the organization's packaged extension and record session creation, ACK, opened job tabs, status events, and confirmation that no final action was activated.

## Implementation in this pass

- Added A6 coverage to `job-autofill/test/connect_handoff.test.js`: exact custom-domain Prepare through the direct external listener and through the relay; the test still rejects wildcard connect behavior.
- Added `isCustomTenantHost` and `CUSTOM_DOMAIN_PREPARE_NOTE` to the web Prepare contract.
- Updated `PrepareProgress` to show the organization-build guidance on a customer-owned domain while preserving the existing generic message on Kiwiply/local hosts.
- Existing `web/scripts/brand-manifest.test.mjs` already proves that a branded package lists custom origins exactly and makes the relay match list equal to the external-connect list; it was re-run in this pass.

## Evidence checked

- `job-autofill/ARCHITECTURE.md` states that the standard build cannot list `jobs.acme.com` and that the organization's own build must list live custom domains exactly for Prepare and connect.
- `docs/enterprise-v2/CUSTOM-DOMAINS-BUILD.md` documents `package-org-extension.mjs`, exact custom-domain manifest rewriting, and the unlisted organization-specific package boundary.
- `web/scripts/brand-manifest.mjs` removes Kiwiply hosts from the organization package and adds the supplied organization origins to `externally_connectable` and the relay content script.
- `job-autofill/src/background/service-worker.js` uses the manifest-derived exact-origin gate for Prepare; `connectOriginAllowed(origin, true)` permits an exact custom origin while the relay's wildcard behavior remains restricted.
- `job-autofill/src/lib/prepare-batch.js` validates the message, organization session, role, API origin, job URLs, and no-submit flow after the origin gate.

## Verification

- `node test/connect_handoff.test.js` — passed: 81 checks, including the new exact custom-domain Prepare direct and relay checks.
- `npm.cmd run test:unit -- src/lib/ent/consultant-ws/prepareBatch.test.ts src/lib/ent/tenant-links.test.ts` — passed: 24 tests, including the tenant hard-coded-link audit.
- `node --test scripts/brand-manifest.test.mjs` — passed: 5 tests.
- Targeted ESLint on the three changed web files — passed with no errors.
- A real customer-owned domain and packaged organization extension were not available in this pass, so the final live no-submit session remains open.

## Safety boundary

No custom-domain credentials, real candidate data, resume upload, or application submission was used. The standard build was not widened to trust arbitrary customer domains. The artifact's entire “Launch and operations” section remains ignored.

## Answer

The code path for custom-domain Prepare is locally covered and the failure guidance is corrected. The exact fix is an organization-branded extension package with the live domain listed exactly; the standard build must remain unable to connect there. The 2.5 code work is complete; only the optional live custom-domain no-submit evidence remains.

## Comments

### 2026-12-19 — Codex

Ticket created and claimed. The pre-fix web contract test was red because the custom-domain boundary message/detector did not exist; after the fix, the focused web, relay, and branded-manifest tests passed. No commit or push was performed.
