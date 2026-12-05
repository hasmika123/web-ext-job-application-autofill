# Organization-owned extension: build, publish, and link

Type: task
Status: claimed
Triage: ready-for-human
Owner: Codex
Started: 2026-12-05

## Problem

An organization-owned extension must be buildable with exact organization origins, connect securely from the organization domain, and have a repeatable publish/update/revocation path. The artifact says the first two pieces are partly present but the organization lifecycle is not evidenced end to end.

## Artifact claim to verify

Point 1.3 says the branded build can list an exact custom domain and the relay supports handoff, but there is no proof of complete organization provisioning, signing, distribution, revocation, or update workflow.

## Work to start

1. Trace the organization branding inputs and generated manifest from configuration through packaging.
2. Verify exact-origin connect and Prepare behavior in the existing tests and generated build.
3. Identify how the organization extension ID/key, API origin, branding, release channel, and update owner are supplied and stored.
4. Check whether a test-organization artifact can be generated without real organization data.
5. Identify concrete missing lifecycle controls: publish, update, disable/revoke, and proof that an old build cannot connect after disablement.

## Safety boundary

Do not sign, publish, distribute, revoke, or change a real organization extension without explicit approval and test-organization inputs. Do not broaden exact-origin allow-lists to wildcard tenant domains. The artifact’s entire “Launch and operations” section remains ignored.

## Acceptance criteria

- The exact inputs and generated manifest entries are evidenced by source, command, or test output.
- Organization-domain connect and Prepare behavior are separated from standard-extension behavior.
- Any missing provisioning, signing, distribution, update, or revocation step is named with an exact proposed fix.
- No claim of live publication or revocation is made without an authenticated publisher/admin system as evidence.

## Comments

### 2026-12-05 — Codex

Ticket created and claimed. Starting with the existing organization branding/package scripts, manifest generation, tenant relay, and handoff tests. No real organization artifact will be signed or published in this pass.

## Evidence and verdict

**Verdict: partially confirmed; not complete.** The repository has a working organization-branded build and exact-origin connection path. It does not have a persisted organization extension identity or a managed publish, update, install-link, or extension-release revocation lifecycle.

### Confirmed work already present

1. **Organization settings are restricted to live custom domains.**
   - `api/src/main/java/com/dossier/api/service/ent/domains/AdminExtensionPackageService.java:65-94` reads only `CUSTOM`, `ACTIVE`, `cert_state = 'ISSUED'` hostnames and returns the primary origin plus the other live origins.
   - The endpoint is admin-only in `AdminExtensionPackageResource.java:16-25` and returns `409 NO_LIVE_DOMAIN` when no eligible domain exists.
   - The returned package fields are branding and routing inputs only: organization ID, slug/name, colour/logo, web origin, origins, and API origin. There is no store item ID, public key, release status, version, or store URL.

2. **The branded package is buildable and rejects unsafe organization origins.**
   - `web/scripts/package-org-extension.mjs:28-36` requires `slug`, `name`, `web`, and `api`, rejects Kiwiply origins, and requires the production build.
   - `web/scripts/brand-extension.mjs:24-25,74-124,160-174` produces a white-label manifest, zip, and store-listing text; it removes the platform manifest key for a first new store item and fails if visible Kiwiply branding remains.
   - A synthetic Aaruna Technologies configuration generated a real scratch zip and listing at `.scratch/kiwiply-artifact-audit/synthetic-org-output/`. The generated manifest had `KeyPresent: False`, exact `https://careers.aaruna.test/*` and `https://jobs.aaruna.test/*` external matches, and no visible Kiwiply branding. This was a local test artifact only; it was not signed, uploaded, or distributed.

3. **Connect and Prepare use exact organization origins through the relay.**
   - `job-autofill/test/connect_handoff.test.js:273-283` verifies that an exactly listed organization domain connects, an unrelated domain is rejected, and a wildcard organization entry cannot connect.
   - The same suite completed `77 passed`; `prepare_batch.test.js` completed `216 passed`; `prepare_batch_page.test.js` completed `71 passed`.
   - The tenant web tests completed `12 passed` across the relay, tenant-connect, and admin package panel tests.

4. **The admin UI currently downloads settings; it does not publish.**
   - `web/src/components/admin-v3/organizations/OrgExtensionPanel.tsx:31-39,48-57` calls the settings endpoint and saves JSON, then instructs an operator to run the packaging script, upload a new unlisted item, and send its link.
   - `web/scripts/package-org-extension.mjs:71-72` prints the same manual next step. There is no publisher API call or release registration in this flow.

### Missing work and exact fixes

#### 1.3-A — Persist the organization extension identity

**Exact work:** create a server-owned organization-extension record. At minimum it needs `org_id`, provider (`CHROME_WEB_STORE`), store item/extension ID, public-key fingerprint, store URL, visibility, lifecycle status (`DRAFT`, `ACTIVE`, `DISABLED`), current package version/build SHA, owner, and created/updated/disabled timestamps. Enforce one active record per organization/provider and audit identity changes.

**Exact fix:** add the migration/entity/repository and an admin-only register/read/disable API. The first package can remain keyless so Chrome assigns the ID; after the item exists, register the assigned ID/public-key fingerprint and use that identity for every later package. Extend the package response and admin panel with the registered identity, status, version, and install URL.

#### 1.3-B — Replace manual-only publication with an owned release path

**Exact work:** the current path stops at a local zip. `docs/enterprise-v2/CUSTOM-DOMAINS-BUILD.md:135-136` explicitly says automated Chrome Web Store uploads and a per-organization update channel are out of scope of that implementation.

**Exact fix:** choose and implement one authenticated publisher owner. The preferred path is a server/CI publisher that targets the registered Chrome Web Store item, uploads the package, records the submitted version/build SHA, and transitions the release to `ACTIVE` only after the provider reports success. If publication remains manual, the register/release API must capture the operator, item ID, version, package hash, approval evidence, and resulting store URL; otherwise there is no auditable proof that the package is the organization’s published item.

#### 1.3-C — Link each organization to its own install URL

**Exact work:** `web/src/components/ent/shell/ConnectExtensionDialog.tsx:4,37-40` always uses the global `EXT_STORE_URL`, which is derived from the pinned platform extension ID in `web/src/lib/extension-signal.ts:19-25,46-50`. The tenant connect page can relay to an organization’s installed extension, but the install instruction does not identify that organization’s item.

**Exact fix:** return the organization’s active store URL from the organization package/release API and pass it into the tenant shell/connect dialog. Show the organization URL only when its release is active; otherwise show a clear “extension is not published yet” state. Keep the global URL only for the standard Kiwiply extension path.

#### 1.3-D — Make updates repeatable and attributable

**Exact work:** today each new version means rerunning the script and manually uploading to every organization’s item. There is no stored current version, item identity, update owner, or package hash.

**Exact fix:** have the release job read the registered organization item, build with the organization’s stored identity/key after the first upload, set a deterministic version, publish the update, and persist provider response/version/hash. Add a release-status view so an admin can see `DRAFT`, `SUBMITTED`, `ACTIVE`, or `FAILED` rather than inferring state from a local zip.

#### 1.3-E — Add extension-release disablement, separate from seat revocation

**Exact work:** existing enterprise account/seat checks can disable a user account, but the organization-extension package has no release record or release-generation check. The extension token carries the organization context, not an organization-extension release identity. Therefore the repository does not prove that disabling one organization’s extension would reject an already issued extension session.

**Exact fix:** add an extension release generation/status to the organization record and include the generation in extension connect-code exchange and refresh state. Add a centralized extension-auth check that rejects disabled releases on extension routes and refresh, and revoke the organization’s extension refresh families when disabling. Because access JWTs are stateless, check the release generation on each extension request (or use an equivalent short-lived/introspection gate) so old access tokens cannot continue past the disable action. Add tests proving that a pre-disable access token, refresh token, and new connect code are rejected, while unrelated organizations remain usable.

### Unverified boundary

The focused Java integration test was compiled but could not execute its seven `OrgDomainsIT` cases because the local Testcontainers configuration supplied the malformed Windows path `:\Users\rs916\Downloads\ngrok-v3-stable-windows-amd64`, causing `InvalidPathException` before test logic ran. This is an environment failure, so the database-backed endpoint behavior remains unverified in this run; the source and existing test assertions document the intended behavior.

### Change status for this point

No 1.3 production source code was changed. The work in this pass is the claimed ticket, read-only evidence, and a synthetic scratch package. The existing 1.1 development-profile fix remains the only production source change in the checkout. No real organization credentials, Chrome Web Store upload, signing, release, distribution, or revocation action was performed. The artifact’s entire “Launch and operations” section remains ignored.
