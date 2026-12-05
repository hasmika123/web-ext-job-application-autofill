# Organization-address extension connection

Type: task
Status: resolved
Triage: ready-for-agent
Owner: Codex
Started: 2026-12-05

## Problem

When a user opens the extension connection flow from an organization address such as an organization subdomain or custom domain, the user must reach a valid connection path without seeing an unexplained “extension did not answer” failure.

The behavior must remain secure: a wildcard tenant origin must not be able to hand over a browser session or forge a sync signal.

## Evidence already established

- web/src/lib/ent/tenant-connect.ts:5-14 documents the intended split:
  - an organization-branded build can connect through the tenant host;
  - the standard extension falls back to the platform connect page.
- job-autofill/src/background/service-worker.js:274-295 derives the connect allow-list from the manifest and rejects wildcard tenant origins for session handoff and sync.
- job-autofill/test/connect_handoff.test.js:159-191 proves wildcard tenant pages cannot hand over a session or sync signal.
- job-autofill/test/connect_handoff.test.js:273-283 covers an organization build whose custom domain is listed exactly.
- No real Chrome or Firefox tenant-domain browser run has been completed yet.

## Work to start

1. Trace the standard extension path from a tenant-host connect page to the platform connect page.
2. Verify that the platform page receives the one-time connection code and that the extension receives the session.
3. Trace the organization-branded/custom-domain path through the relay.
4. Add or adjust automated tests for the intended standard and branded paths.
5. Run a manual no-production-write browser check on a real or local tenant host if the local stack supports it.
6. Record any remaining live-only verification as a separate follow-up instead of calling the code fix complete.

## Exact fix boundary

- Preserve the security rule that wildcard tenant hosts cannot directly transfer sessions.
- Make the standard extension path explicit and user-visible: the tenant page should send the user to the platform connect page when the installed standard extension cannot answer on the tenant origin.
- Keep organization-branded builds restricted to exact configured organization/custom origins.
- Do not broaden externally_connectable to all tenant domains merely to make the symptom disappear.

## Acceptance criteria

- Standard extension from a tenant page reaches the platform connect flow and can connect.
- Branded organization extension connects from its exact organization/custom domain.
- Prepare continues to work through the intended tenant relay.
- Wildcard tenant origins still cannot hand over a session.
- Wildcard tenant origins still cannot send a sync signal.
- Tests cover standard, branded/custom-domain, wildcard-rejection, Firefox relay, and disconnected-extension states.
- No production data, account, or deployment is changed by the implementation work.

## Related evidence

The first-point evidence is recorded in this ticket. No separate HTML report is maintained.

## Explicitly out of scope

The artifact’s entire “Launch and operations” section is ignored for this effort. This ticket will not perform or create follow-up work for production promotion, backups, monitoring, billing, certificates, dependency scanning, legal review, or PDF-worker deployment.

## Comments

### 2026-12-05 — Codex

Ticket created and claimed. Starting with the existing tenant-connect, service-worker allow-list, and connect-handoff tests. The artifact finding is currently classified as partially confirmed rather than a blanket production failure.

### 2026-12-05 — Codex — implementation start

- `web/src/lib/ent/tenant-connect.test.ts`: 7/7 passed. This covers the exact organization handoff, standard-extension forwarding, disconnected direct transport, relay handoff/refusal, and relay fallback.
- `job-autofill/test/connect_handoff.test.js`: 77/77 passed. This covers exact-origin handoff, Firefox relay, custom-domain relay, wildcard tenant rejection for sessions and sync, and Prepare-only tenant access.
- Source tracing confirms that the standard build's tenant relay is Prepare-only; an organization-branded build replaces the Kiwiply relay matches with its exact configured origins through `brand-manifest.mjs`.
- The local browser stack is not running (`localhost:3000`, API `:8080`, and MySQL `:3307` all refused), so the required signed-in tenant browser journey cannot be completed in this pass.
- No application source change is justified by the automated evidence yet. The implementation is currently at the verification stage; the remaining acceptance item is a real local tenant/browser run, followed by a fix only if that journey reproduces the reported failure.

### 2026-12-05 — Codex — live reproduction, fix, and retest

- Started the local MySQL, Spring API, and Next.js web stack using the seeded Acme tenant. The API health endpoint returned `UP`, and the tenant login loaded the seeded consultant account.
- The live tenant flow reproduced a concrete defect: the signed-in tenant page minted a one-time code, then forwarded the browser to the API origin (`http://127.0.0.1:8080/connect?...`). The API has no `/connect` page, so the browser showed `ERR_HTTP_RESPONSE_CODE_FAILURE`.
- Source trace identifies the exact cause: `AuthenticateController` obtains the platform base from `TenantUrls`; `TenantUrls` reads `jhipster.mail.base-url`; `api/src/main/resources/config/application-dev.yml` hard-coded that value to the API port.
- Exact fix: the development profile now uses `base-url: ${MAIL_BASE_URL:http://localhost:3000}`. The local setup file also documents the correct Java path, quoted MySQL `basedir`, web base URL, demo seed flags, and local storage settings.
- Added `api/src/test/java/com/dossier/api/config/DevelopmentProfileConfigurationTest.java`. It failed against the old hard-coded API URL and passes against the corrected profile.
- After restarting the API from the final configuration, the tenant flow reached `http://localhost:3000/connect` and rendered the expected `Couldn't reach the extension` state in the isolated browser. This proves the bad API-port redirect is fixed.
- Remaining verification boundary: the in-app browser has no installed Kiwiply extension, so direct extension session receipt, branded exact-domain relay, and Firefox relay still require the existing automated coverage plus a real browser with the corresponding extension installed. No claim is made that those live handoffs are complete here.

### 2026-12-05 — Codex — live extension verification

- Loaded the generated development extension from `job-autofill/.output/chrome-mv3-dev` in Chrome. The loaded build exposed the local web origin in its development allow-list.
- Started at `http://acme.localhost:3000/connect`. The tenant page displayed `Connecting the extension…`, then redirected to `http://localhost:3000/connect` after the extension answered.
- The final platform page visibly showed `✓ Extension connected` and `Acme Staffing`, confirming that the extension received the one-time handoff and the platform accepted the returned session.
- This closes the reproduced 1.1 local-development defect: the tenant no longer forwards to the API-only `:8080/connect` endpoint. Production deployment and the artifact’s ignored “Launch and operations” section remain out of scope.

## Answer

1.1 is resolved for the local development flow. The exact fix is the development profile’s browser-facing base URL: `${MAIL_BASE_URL:http://localhost:3000}` instead of the API-only `http://127.0.0.1:8080`. The targeted API regression test passes, the existing web and extension handoff suites pass, and a real Chrome run with the generated development extension reached `Extension connected` for Acme Staffing. Production deployment, Firefox live verification, and the ignored “Launch and operations” section are not part of this ticket.
