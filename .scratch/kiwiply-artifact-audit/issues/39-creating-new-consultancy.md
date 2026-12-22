# 39 — Creating a new consultancy

Status: resolved
Triage: needs-triage
Type: task
Owner: Codex
Started: 2026-12-22

Artifact point: 6.10
Artifact title: Creating a new consultancy
Repository-only dependencies: `AdminOrgResource` / `AdminOrgService.create`, `AdminOrgDTOs.Created`, `CreateOrganizationDialog.tsx`, `OrganizationsPage.tsx`, `AccountOnboardingNotices`, and the existing tenant invite/activation and forced-password-change flows. These are implementation dependencies only; they are not separate artifact points.

## Finding

The artifact's 6.10 finding is valid in the security/usability sense: the platform admin creates the organization and owner account, receives the clear-text temporary password in the response/UI, and must hand it to the owner outside the product. The owner then signs in on the tenant host and changes it. This is a manual credential handoff and is the remaining onboarding gap.

There is an important current-code nuance: `AccountOnboardingNotices` already sends the owner a branded account-created e-mail containing the tenant sign-in URL, but it deliberately does not send the temporary password. The organization-create UI still says “No e-mail is sent” because the credential itself is not e-mailed. The gap is therefore not “no message at all”; it is the lack of a secure owner-controlled activation/sign-in handoff that removes the staff member from the credential path.

## Exact work

Decision 4's recommended owner-controlled activation flow was selected. The exact work completed is:

1. **Create and resend flow:** platform staff still create the organization, but the API now issues a one-time activation key for a newly created owner and sends it after the transaction commits. The owner reset action rotates the old key and sends a fresh link only while the owner still has the first-password flag.
2. **Token and account rules:** the key uses the existing reset-key column with an owner-only marker, is consumed under a row lock, expires with the configured owner temporary-password window, clears itself after success, and requires the active OWNER seat. Separate-account owners must activate on their own tenant host. A legacy shared owner can use the platform fallback only when there is exactly one active OWNER seat.
3. **Response and UI contract:** `Created` and `ResetResult` no longer contain `tempPassword` or a token. They return only owner email/account state and expiry metadata. The admin UI confirms that the owner activation email was queued and never displays or handles a password or token. Employee temporary-password onboarding remains unchanged.
4. **Email and audit:** the owner receives a branded organization email with the activation URL after commit. The link is not included in admin notices, audit details, debug mail logs, or API responses. Successful activation writes a high-risk `OWNER_ACTIVATION` organization audit row without credential material.

## Evidence checked

- Claude artifact point 6.10: **Creating a new consultancy**, status **OPEN**, size **S–M**, Decision 4; the exact remaining gap is: “Only Kiwiply staff can create an organization, and the owner's temporary password is shown to staff to pass on by hand.”
- The artifact's Decision 4 recommends staff creation with an emailed owner sign-in link instead of hand-delivering a temporary password; the decision is not marked as accepted in the artifact.
- `AdminOrgResource POST /api/admin/orgs` calls `AdminOrgService.create` and returns `AdminOrgDTOs.Created`.
- `AdminOrgService.create` now issues the owner activation after the OWNER seat exists, calls `AccountOnboardingNotices.ownerActivation`, and returns expiry metadata only.
- `OwnerActivationService` validates the marked key, expiry, tenant/legacy routing, active OWNER seat, and one-time consumption while the user row is locked.
- `AdminOrgDTOs.Created` and `ResetResult`, plus `web/src/lib/admin-orgs.ts`, contain no clear-text owner credential fields.
- `CreateOrganizationDialog.tsx`, `OrganizationsPage.tsx`, and `OrganizationDetailPage.tsx` use `OwnerActivationDialog`; employee `TempPasswordDialog` paths remain in place.
- `AccountOnboardingNotices.ownerActivation` registers the email after commit, and `MailService` renders `ownerActivationEmail.html` with the organization's published brand.
- `AccountResource.finishPasswordReset` routes only marked owner keys through the activation service; ordinary reset keys retain the existing reset flow.
- Integration tests were updated for owner activation, one-time use, wrong-host refusal, legacy fallback, response secrecy, resend rotation, and unchanged employee temporary-password behavior. `AccountEmailTemplatesTest` covers the owner email template.
- `TenantChangePasswordPage` and `proxy.ts` enforce the first-sign-in forced-password-change state; the owner cannot use the rest of the tenant until choosing a new password.
- `docs/enterprise-v2/19-separate-enterprise-accounts.md` records the current enterprise-account creation/forced-change behavior and the separate-account isolation rules that a new activation link must preserve.

## Answer

6.10 is resolved locally on `develop2` for the selected Decision 4 flow. The production implementation, admin UI contract, email template, activation lifecycle, audit event, and focused tests are present. No clear-text owner password or activation token is returned to platform staff.

Verification boundary:

- Focused web verification passed: 3 test files, 23 tests; focused ESLint passed.
- Full API compile/test execution is still blocked by the pre-existing branch error that `OrgLicenseService` references the missing `OrgLicenseCatalog` type. That unrelated license issue was not changed.
- The existing `OrganizationDetailPage` suite also has a separate `BreakGlassAccessPanel` fixture error before most assertions run; the new activation dialog and reset UI were verified in isolated tests.
- Live email delivery and browser/tenant-host verification remain environment checks, not completed by this local change.

## Comments

### 2026-12-22 — Codex

Claimed after reading the exact artifact card and tracing the organization-create response, UI, onboarding e-mail, and forced-password-change path. Paused before editing because the remaining choice changes the authentication contract.

### 2026-12-22 — Codex

Implemented the artifact's recommended Decision 4 owner-activation flow. The API no longer returns owner temporary passwords; activation is one-time, expiry-bound, owner-seat checked, tenant-scoped where separate accounts are enabled, and email-led. Focused web tests and lint passed. API verification is recorded as blocked only by the unrelated missing `OrgLicenseCatalog` type.
