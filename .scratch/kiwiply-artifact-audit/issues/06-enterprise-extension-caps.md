# 1.6 Enterprise extension caps

Status: resolved
Triage: ready-for-agent

## Finding

The artifact's point 1.6 is partially confirmed. The API already returns a machine-readable `RESUME_LIMIT` response with `limit`, `count`, and `plan`, and it already has an organization-specific cap setting. The missing enterprise-extension proof exposed a real routing defect: extension requests run on the platform API host, but the cap resolver only consulted tenant-host context. An enterprise extension could therefore be evaluated against the personal Free cap.

The extension panel also treated every non-Pro cap response as a personal Free upgrade case. An organization cap could receive a personal pricing CTA, which is the wrong action for an enterprise seat.

## Exact work

1. Resolve the organization from a verified enterprise extension token's `ext=1` + `tid` claims when there is no tenant-host context.
2. Preserve the organization-specific `RESUME_LIMIT` response (`plan: ORGANIZATION`) so the server remains authoritative for the cap and the panel can explain that an admin action is required.
3. Prevent the extension from showing a personal Pro/pricing CTA for an organization seat, including when a stale/malformed server response says `FREE` but the cached account is enterprise.
4. Serialize resume admission per account with a pessimistic user-row lock so concurrent create requests cannot both pass the count check at the cap boundary.
5. Add API and extension state coverage for an active enterprise seat without a personal/add-on license, the organization cap boundary, personal/Pro CTA behavior, and the existing suspended-seat refusal path.

## Exact fix

- `OrgResumeCap.orgOfThisRequest()` now accepts `SecurityUtils.currentExtensionTenant()` before falling back to tenant-host context.
- `ProfileService` locks the authenticated user row before cap admission; the same transaction then counts live resumes and inserts the new row.
- The panel's cap decision returns a message-only result for `PRO` and `ORGANIZATION` caps and never adds a personal upgrade CTA for an enterprise account.
- A small vanilla helper keeps the panel state matrix testable without booting the React drawer.

## Evidence

- `api/src/main/java/com/dossier/api/config/ExtensionRoutes.java` allows the extension's profile resume routes on the platform host.
- `api/src/main/java/com/dossier/api/security/SecurityUtils.java` defines the verified extension token's organization claim and `currentExtensionTenant()`.
- `api/src/main/java/com/dossier/api/service/settings/EnterpriseSettingKeys.java` defines `org.license.resumes.max` as an organization cap, separate from personal plans.
- `api/src/test/java/com/dossier/api/web/rest/ent/ExtensionWorldIT.java` encodes the end-to-end proof that five resumes fit an organization cap of five through an enterprise extension token on the platform host, while the sixth returns `402 RESUME_LIMIT`, `plan: ORGANIZATION`, `limit: 5`, and `count: 5`.
- `job-autofill/test/resume_cap.test.js` proves Free keeps its CTA, Pro has no CTA, Organization has no personal CTA, and a cached enterprise account suppresses a stale personal CTA.

## Acceptance criteria

- An enterprise extension uses the organization cap on `/api/profile/resumes` and does not fall back to the personal Free cap.
- A cap response identifies `plan: ORGANIZATION` and preserves its limit/count evidence.
- The extension never sends an enterprise seat to personal pricing because its organization cap was reached.
- A concurrent create cannot cross the live-resume cap for one account.
- A suspended enterprise seat is refused by the existing token gate; no bypass is introduced.

## Safety boundary

No real organization account, production database, extension publication, signing, distribution, or revocation state is changed. The artifact's entire “Launch and operations” section remains ignored.

## Comments

### 2026-12-17 — Codex

Ticket created and claimed. Source tracing found a concrete platform-host gap in the organization cap lookup and a personal-upgrade CTA bug in the extension panel.

### 2026-12-17 — Codex — implementation

Implemented the server and extension fixes described above. The enterprise extension token's verified `tid` is now used when the request is on the platform API host, the authenticated user row is locked during resume-cap admission, and the panel suppresses personal pricing actions for organization seats and organization-cap responses.

Executed verification:

- `npm.cmd run typecheck --workspace job-autofill` — passed.
- `npm.cmd test --workspace job-autofill` — passed, including `RESUME_CAP 4 passed`, tracking, enterprise-account, connect-handoff, and build-host coverage.
- `./gradlew.bat test --tests com.dossier.api.service.ent.resumes.OrgResumeCapTest` — `BUILD SUCCESSFUL`; this includes the verified `ext=1` + `tid=9` platform-host resolution test.
- The existing suspended-seat refusal coverage remains in `ConnectCodeIT`; no route or token-gate bypass was introduced.

The dedicated `integrationTest` invocation compiled the new API integration test but could not start the Spring context because the local Testcontainers configuration currently passes the malformed Windows path `:\Users\rs916\Downloads\ngrok-v3-stable-windows-amd64`. Therefore the end-to-end `ExtensionWorldIT` case is source-verified and compiled, but not claimed as executed in this environment.

## Answer

Point 1.6 is implemented and ready for human verification after the existing Testcontainers/ngrok path is repaired. Enterprise extension resume creation now uses the organization license cap on the platform host, preserves the machine-readable organization refusal, avoids personal upgrade CTAs, and serializes the per-account cap check. No production organization, publication, signing, distribution, revocation, or other “Launch and operations” work was performed.
