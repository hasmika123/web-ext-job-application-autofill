# 5.1 Matching: a switch on a page, and every organization covered

Status: resolved
Triage: ready-for-agent
Type: task
Owner: Codex
Started: 2026-12-20

## Finding

The artifact's 5.1 finding was valid in the checkout:

1. `OrgMatchJob` read the platform-admin `enterprise.matching.enabled` flag and protected the
   nightly pass with a lease, but no organization settings page exposed an organization-level
   opt-in.
2. The scheduled path already refused an individual consultant without the live
   `ai.job_matching` license, matching consent, or available allowance. That entitlement behavior
   was present and was preserved; it was not evidence that every organization had a usable switch.
3. The case-insensitive skill-overlap calculation was duplicated in the marketer match rules,
   consultant job discovery, and consultant match details.

## Exact work

1. Add a single `OrgMatchingSettings` reader. The platform flag remains the master switch; an
   organization's own `org_setting` row is OFF by default and must also be true before the
   nightly producer reads consultants for that organization.
2. Add `GET` and `PUT /api/orgs/{orgId}/org-settings/matching`, protected by the existing
   `org.settings.manage` gate. Return the platform state, organization state, and active licensed
   coverage. Validate the boolean-only body, refuse writes with `MATCHING_PLATFORM_OFF` while the
   platform master is off, and audit each changed opt-in.
3. Add a Matching tab to Organization Settings using the existing Kiwiply UI components. It
   explains the nightly/manual-review boundary, shows licensed consultant coverage, disables the
   switch when the platform feature is unavailable, and autosaves with the existing Undo pattern.
4. Move the case-insensitive, trimmed skill-overlap calculation into the shared `SkillOverlap`
   utility and make marketer rules, job discovery, and match details use it without changing the
   scoring contract.
5. Add unit, BFF, component, typecheck, PII-safety, and Spring integration coverage.

## Done looks like

- Platform administrators retain the global master switch.
- An organization administrator can see and audit the organization's own matching opt-in.
- A nightly run skips an opted-out organization before loading consultant profiles or calling the
  matching service.
- Licensed coverage is organization-scoped and counts active consultants whose live license has
  the AI matching feature.
- The existing license, consent, allowance, lease, tenant, and no-submit boundaries remain in
  force.
- All three skill-overlap consumers use one deterministic, case-insensitive implementation.

## Evidence checked

- Artifact point 5.1: `OrgMatchJob.java:118`, `OrgMatchService.java:178,214`; the card states the
  nightly job reads the global flag, no page shows it, only licensed organizations receive AI
  matches, and the skill scorer is copied in three services.
- `OrgMatchJob`: global switch, lease, organization enumeration, active/marketed consultant
  selection, effective assignment proof, and expected entitlement skip codes.
- `OpportunityMatchingEntitlementService.reserveSystem`: live `ai.job_matching` license,
  full-consent assignment proof, allowance reservation, and typed refusal behavior.
- `MktMatchRules`, `JobDiscoveryService`, and `JobMatchesService`: the three duplicated skill
  membership/percentage paths now delegate to `SkillOverlap`.
- `OrgPrepareSettingsService` and `PrepareSettingsSection`: existing organization-settings API,
  audit, licensing coverage, UI switch, and autosave conventions reused.

## Safety boundary

This ticket does not enable the platform master, grant licenses, relax consent or allowance
checks, create applications, submit applications, or work on the artifact's ignored “Launch and
operations” section. Scheduled AI matching remains unavailable to unlicensed or consent-missing
consultants; no free rule-based nightly fallback was invented.

## Verification performed

- Full non-integration API unit suite passed, including `SkillOverlapTest`, `MktMatchRulesTest`,
  `OrgMatchingSettingsTest`, `OrgMatchingSettingsServiceTest`, and `OrgMatchJobTest`.
- Web targeted Vitest suite passed: 4 files, 22 tests, including the matching client, BFF route,
  Matching section, and Organization Settings regression.
- Web TypeScript typecheck passed.
- Targeted web ESLint passed.
- The PII endpoint-coverage test passed after adding the boolean-only endpoint to the existing
  allowlist.
- The new `OrgMatchingSettingsIT` compiles, but local execution is blocked before Spring starts
  by the machine's malformed Testcontainers executable path (`:\Users\rs916\Downloads\ngrok...`).
- No commit or push was made for 5.1.

## Resolution comment

### 2026-12-20 — Codex

Resolved locally on `develop2` after adding the organization-level matching switch and settings
surface, preserving the existing entitlement gates, centralizing skill overlap, and passing the
focused API/web checks. The change remains uncommitted and unpublished pending explicit approval.
