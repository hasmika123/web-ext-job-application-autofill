# 6.6 Single sign-on and audited support access

Status: partial-code-complete
Triage: ready-for-agent
Type: task
Owner: Codex
Started: 2026-12-21

Artifact point: 6.6
Artifact title: Single sign-on and audited support access
Repository-only dependencies: X6.17 (platform admin break-glass), X12.4/X12.10/X12.11 (SSO, JIT mapping and MFA/passkeys); these repository IDs are not artifact point 6.6.

## Finding

The artifact's 6.6 finding is valid and has two separate implementation boundaries:

1. The repository had no tenant SSO connection even though a personal Google verifier and BFF route already existed. The artifact's Decisions needed section still asks which SSO providers and libraries should be supported, so a provider-specific implementation must remain explicitly scoped. Google is now selected as the first provider for this implementation slice; no SAML or second provider was invented.
2. Platform support access is not enforced. `admin.support_access_hours` is only an unenforced setting, while the existing security design requires a typed reason, fresh MFA, a short-lived allow-listed read grant, tenant-visible HIGH audit, owner/security notification, and revocation.
3. Admin email-OTP MFA exists but is disabled by default in production and is not the TOTP/passkey staff-MFA contract described by the security design.

## Exact work

1. Implement the documented break-glass support-access seam first: an organization-scoped short-lived grant, reason and step-up-MFA validation, allow-listed projections, tenant audit rows, owner/security notifications, revocation, and an admin grant log.
2. Add focused isolation and refusal coverage so no tenant data is readable without an active grant and unsupported projections cannot be requested.
3. Wire the selected Google provider through the existing GIS/BFF/API seam. Reuse the API's verified-token and tenant-binding path; do not invent a SAML/OIDC provider contract or a second provider.
4. Revisit mandatory staff TOTP/passkeys after the provider/library decision; the existing email OTP cannot be reported as the completed 6.6 MFA outcome.

## Evidence checked

- Claude artifact point 6.6: “Single sign-on and audited support access”; status `OPEN`; its finding says there is no SSO or passkeys, break-glass support access is only a setting, and admin two-step sign-in is off in production.
- Claude artifact Decisions needed, item 10: SSO providers and libraries were not selected in the artifact; the owner selected Google as the first local provider slice for this ticket, with no second provider or new library added.
- `api/src/main/java/com/dossier/api/service/settings/AdminSettingKeys.java`: `admin.support_access_hours` is declared with an explicit `NOT_ENFORCED` description.
- `api/src/main/resources/config/application-prod.yml`: `dossier.admin.mfa-enabled` defaults to `false`.
- `docs/enterprise-v2/08-decisions-for-user.md` E8 and `docs/enterprise-v2/07-backlog.md` X6.17: the approved break-glass contract is a typed reason, MFA re-auth, a 15-minute grant, allow-listed projections, HIGH tenant audit, owner notification and security logging.
- `docs/design/admin/rbac-audit-mfa-impersonation.md`: staff MFA, short sessions, fresh re-auth for HIGH actions, no login-as, and audited support-access rules.
- `api/src/main/java/com/dossier/api/service/AdminMfaService.java`: the existing admin email OTP is optional, email-dependent, and controlled by the production-off setting.
- `web/src/components/admin-v3/security/SecurityPage.tsx`: the current platform Security page renders sample data and has no live grant or support-access controls.

## Verification boundary

Google is selected as the first provider for the local implementation slice, but no live identity-provider sign-in or production MFA rollout will be claimed without configured credentials and a real browser/API environment. Passkeys and staff TOTP remain separate open work. Break-glass integration and notification behavior still require a running Spring/MySQL stack for final verification.

## Current implementation slice

The first backend slice is now implemented locally:

- `support.access` is a separate authority from `ROLE_ADMIN` and the new break-glass resource requires both.
- Admin MFA challenges are purpose-bound, so a `BREAK_GLASS` code cannot be exchanged through the normal login MFA endpoint; break-glass codes default to a separate five-minute TTL.
- `break_glass_grant` stores the admin, organization, typed reason, allow-listed projections, creation/expiry and revocation timestamps.
- `POST /api/admin/orgs/{id}/break-glass/challenge`, `POST /api/admin/orgs/{id}/break-glass`, `GET .../break-glass`, and `DELETE .../break-glass` enforce the grant lifecycle.
- `GET /api/admin/orgs/{id}/break-glass/read/{projection}` is wired for the five documented projections: organization summary, members, licenses/usage, hostnames and audit tail. It calls the grant guard before reading and writes a HIGH tenant audit row for every allowed read.
- Owner notification is controlled by the live `enterprise.breakglass.notify_owner` setting and is deduplicated by recipient per grant; the configured `dossier.admin.email` mailbox receives a security alert.
- `GET /api/admin/security/break-glass` now exposes a paginated, filterable grant log (admin, organization, status and created-time range) containing grant metadata only; `GET .../export` returns spreadsheet-safe CSV and writes an `EXPORT` admin-audit row.
- The platform Security page now has a live `Support access` tab using the existing admin kit, with status filtering, CSV export and a link to the admin audit log. The other legacy Security tabs remain explicitly labelled sample data.
- The organization detail page now has a `Request access` sheet that requires a 20-character reason, a minimum projection selection and a purpose-bound step-up code; an active-grant banner shows the countdown, exposes only the granted projection tabs, and supports explicit revoke. Each selected projection calls the audited read endpoint.
- Focused unit tests cover reason/projection validation, purpose-bound MFA, active-grant checks, audit writes, expiry/revocation, grant-log mapping and audited formula-safe export. The focused Gradle run is currently blocked by the pre-existing missing `OrgLicenseCatalog` source noted below.

The audited break-glass support-access slice is complete locally. The Google-first tenant sign-in slice is wired locally; stable provider-subject linking, passkeys, mandatory staff TOTP and live identity-provider verification remain open.

## Google-first implementation slice

The first provider decision is now recorded for this ticket: Google. The implementation reuses the existing Google Identity Services browser component, the same-origin `/api/auth/google` BFF route, and the existing Spring verifier/controller. The tenant login no longer renders a dead `/sso/google` anchor:

- `PublicTenantService` advertises `login.google` only when the shared verifier is configured, `org.security.google_signin` is true, and the current or primary host has `google_origin_registered=true`.
- `BrandedLogin` renders the official GIS-backed Google control in the existing tenant login theme and maps the API's `NOT_A_MEMBER` response to the existing calm account-switch state.
- A successful tenant Google sign-in keeps the existing same-host `next` guard and lands at the tenant root when no `next` is supplied.
- The API still performs verified-email enterprise account lookup on a tenant host, refuses personal-only/unknown accounts there, and issues the tenant-bound session through the existing `tid`/`hid` binding path. No new provider dependency was added.
- X3.7's platform control is local: `/api/admin/domains/{id}/google-origin` requires a reason, writes the host registration flag, and records platform plus tenant audit rows; the Organization Security setting is reasoned and audited as `googleSignIn`.

This does not close all of artifact 6.6. The current API contract maps Google accounts by verified email, not a persisted issuer-plus-subject identity link; live Google credentials/browser callback verification was not available in this checkout; passkeys and mandatory staff TOTP remain open. The focused web suite passes (34/34), including the registered-origin admin action and organization opt-in flow, while focused API test compilation stops at the pre-existing missing `OrgLicenseCatalog` referenced by `OrgLicenseService`.

## Comments

### 2026-12-21 — Codex

Claimed after re-reading the exact artifact card and separating artifact 6.6 from repository-only X6.6. The first executable slice is the documented break-glass support-access enforcement; SSO/passkeys remain decision-blocked.

### 2026-12-21 — Codex

Implemented the grant/MFA/audit enforcement slice locally. Focused Gradle verification was attempted, but the API baseline currently fails before tests because `OrgLicenseService` references the absent `OrgLicenseCatalog` class; that failure is present before this ticket's changes and was not modified.

### 2026-12-21 — Codex

Completed the remaining local support-access slice: the Security page now reads the live grant log, filters by support admin/status, links to the admin audit, and downloads an audited CSV. The 6.6 ticket remains partial overall only for the artifact's separate SSO/passkey decision and implementation.

The organization request sheet, active countdown/revoke banner and projection reads are now wired through the admin BFF. Focused web route tests pass (18/18); focused ESLint passes. The API compile remains blocked at the baseline `OrgLicenseCatalog` error.

### 2026-12-21 — Codex

Owner selected Google as the first 6.6 provider. The tenant public-login flag now follows the configured Google verifier, the branded Google control uses the existing GIS/BFF flow instead of the dead `/sso/google` link, and tenant `NOT_A_MEMBER`/redirect handling is covered by the focused branded-login suite (18/18). API tenant-auth verification was attempted but remains compile-blocked by the pre-existing missing `OrgLicenseCatalog`; no live Google identity-provider verification was claimed.

### 2026-12-21 — Codex

Closed the remaining local Google gate edge case: withdrawing a registered origin no longer traps an already-enabled organization in a checked, disabled switch; its admin can turn the opt-in off. Web regression coverage now includes the platform-admin reason sheet, the registered-origin UI gate and the audited organization opt-in request. The focused web suite is 34/34; the API compile remains blocked before tests by the same unrelated `OrgLicenseCatalog` source error.
