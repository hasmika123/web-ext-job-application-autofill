# 36 — Custom-domain leftovers

Status: partial-code-complete
Triage: ready-for-agent
Type: task
Owner: Codex
Started: 2026-12-21

Artifact point: 6.7
Artifact title: Custom-domain leftovers
Repository-only dependencies: X3.2 (custom-domain verification), X3.3/X3.6 (certificate lifecycle), X1.4/X2.6 (tenant resolution and web routing), X2.10/U7.0 (tenant links and notifications). These repository IDs are implementation dependencies only; they are not artifact point 6.7.

## Finding

The artifact's 6.7 finding is valid. The custom-domain build had three explicit leftovers: there was no redirect from a non-primary address to the organization's main address, the proxy and CAA guidance was only a sentence rather than a diagnostic, and domain failures were logged without notifying the people who manage domains.

## Exact work

1. Add a page-only, tenant-safe redirect from non-primary custom domains to the usable primary host. Preserve authentication helpers, APIs, assets, ACME well-known paths, and the organization's default reachable subdomain behavior.
2. Detect the documented proxy-range and inherited CAA conditions without making those diagnostics replace ownership or routing verification. Show the exact DNS-only and Let's Encrypt CAA fix in the setup UI.
3. Notify active `domains.manage` members when a DNS or certificate failure enters a new failing state. Store a locked in-app notice and send an organization-branded email, deduplicated for the failure transition.

## Evidence checked

- Claude artifact point 6.7: **Custom-domain leftovers**, status `OPEN`; finding: “No redirect to the main address; proxy and CAA help is one sentence; no email when a domain fails.”
- `docs/enterprise-v2/CUSTOM-DOMAINS-BUILD.md`: A4b explicitly left redirecting, proxy/CAA diagnostics, and domain-failure notifications out of scope.
- `docs/enterprise-v2/10-domain-routing.md` sections 4.2, 4.4, 5.4 and 6: `PROXIED`, inherited `CAA_BLOCKS_LE`, page-only `308` behavior, auth and `/.well-known/*` exclusions, and failure-notification expectations.
- `docs/enterprise-v2/08-decisions-for-user.md` B6: non-primary ACTIVE hosts redirect while the Kiwiply subdomain remains reachable by default.
- Cloudflare's published IPv4 ranges are used as the documented default proxy ranges: [Cloudflare IP ranges](https://www.cloudflare.com/ips/).

## Current implementation slice

- `HostnameVerifier` now adds CAA lookup/inheritance and proxy-range diagnostics; the `enterprise.domains.proxy_ranges` setting is editable with the documented Cloudflare ranges as its default. Both findings remain advisory so the TXT/CNAME/A ownership and routing result stays authoritative.
- `OrgDomainService.Instructions` and the Domains page now expose separate proxy, CAA, and TTL guidance. `checkText()` explains `PROXIED`, `CAA_BLOCKS_LE`, and certificate CAA/TLS failures.
- `PublicTenantDTO` exposes `primaryHost` and `redirect`; `PublicTenantService` derives the usable primary address and organization-owned redirect policy. `web/src/proxy.ts` emits `308` only for GET/HEAD page requests and keeps helper/API/asset/ACME paths local.
- `HostnameFailureNotifier` is called only when `failingSince` is first set or a certificate changes to FAILED. It targets active `domains.manage` members, uses the locked `ORG_DOMAIN` notification kind, sends the organization's published brand, and deduplicates each transition.
- Focused web verification passed: 3 files, 52 tests. The API compile reaches the existing repository-wide failure in `OrgLicenseService.java` because `OrgLicenseCatalog` is missing, before the focused Java tests can run.

## Verification boundary

This is locally code-complete for the three artifact gaps, but it is not a live DNS/TLS or deployed edge verification. The API focused tests could not execute until the unrelated `OrgLicenseCatalog` compile error is resolved. The Let's Encrypt weekly counter and ask-rate alert remain outside this slice, and section 7 (Launch and operations) remains intentionally ignored.

## Comments

### 2026-12-21 — Codex

Claimed after re-reading the exact artifact card and separating artifact 6.7 from repository-only Enterprise V2 IDs. Implemented the redirect, proxy/CAA diagnostics, and failure-notification slice locally; no commit or push was made.
