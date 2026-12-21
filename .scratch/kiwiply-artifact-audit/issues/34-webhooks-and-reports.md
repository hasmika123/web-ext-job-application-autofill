# 6.5 Webhooks and reports

Status: resolved
Triage: ready-for-human
Type: task
Owner: Codex
Started: 2026-12-21

Artifact point: 6.5
Artifact title: Webhooks and reports
Repository-only dependencies: none; repository `X6.5` is not this artifact point.

## Finding

The artifact's 6.5 finding was valid. The repository had a real organization reports overview limited to 30/90 days and inert report-definition/run/recipient/export tables, but no saved-report execution or scheduled-report path. It also had no organization outbound-webhook implementation. The missing paths are now implemented locally.

## Exact work

1. Add the report scheduling seam over the existing `report_definition` schedule columns. It must calculate the next UTC occurrence for `NONE`, `WEEKLY`, and `MONTHLY` without relying on wall-clock sleeps or duplicating date math in callers.
2. Add a scheduled report runner using the repository's existing `JobLeaseService` pattern. It must select only active definitions whose `next_run_at` is due, advance each definition safely, and expose a directly callable pass for focused tests.
3. Add the report-library/run-result API and UI over the existing report data and permission model, including the existing 30/90-day report windows, manual runs, history, schedules, and CSV exports.
4. Add outbound webhooks as a separate slice with the documented URL guard, redacted event payloads, signed deliveries, retry/dead-letter behavior, redelivery, delivery history, and organization isolation coverage.

## Evidence checked

- Claude artifact point 6.5: `Webhooks and reports`; status `OPEN`; its finding says there are no outbound webhooks or scheduled reports and reports cover only 30 or 90 days.
- `web/src/components/ent/reports/ReportsPage.tsx` and `web/src/lib/ent/reports.ts`: the current page fetches only the overview and exposes only the `RANGES` values 30 and 90.
- `api/src/main/java/com/dossier/api/web/rest/ent/OrgReportsResource.java`: only overview and CSV export routes exist.
- `api/src/main/java/com/dossier/api/service/ent/reports/OrgReportsService.java`: `parseRange` accepts only 30/90-day ranges.
- `api/src/main/java/com/dossier/api/domain/ent/ops/ReportDefinition.java` and `api/src/main/resources/config/liquibase/changelog/20261101010000_ent_ops_data.xml`: saved report schedule columns already exist (`schedule_frequency`, `schedule_day`, `schedule_time`, `next_run_at`), but no service consumes them.
- `api/src/main/java/com/dossier/api/service/privacy/JobLeaseService.java`: the existing cross-instance lease seam is available for scheduled work; this repository does not contain ShedLock.
- `docs/enterprise-v2/deferred/org-admin-pages.md`: the documented reports contract calls for a report library, manual/scheduled runs, history, CSV export, and an hourly job; its integrations section separately defines outbound webhooks.
- `rg` over `api/src/main/java` found no `org_webhook` entity, repository, resource, dispatcher, or delivery job.
- Existing source evidence for event producers: `OrgAuditService` records license, matching, submission, interview, offer, placement, approval, escalation and hostname actions; `JpaMatchingUsageLedger` maintains the organization usage counters; consultant offer responses are handled by `ConsultantOffersService`.

## Current disposition

6.5 is resolved in code on local `develop2`. The report library currently exposes the one report source with a real computation (`pipeline_overview`); HR, Finance and Executive report families remain intentionally absent because artifact point 6.4 is deferred. No repository-only `X6.5` work is being used as evidence for this artifact point.

## Verification

- Added `api/src/main/java/com/dossier/api/service/ent/reports/ReportScheduleCalculator.java` as the public scheduling seam. It handles `NONE`, weekly ISO day/time, monthly day/time, strict-after rollover, UTC conversion, and short-month clamping for day 29-31 schedules.
- Added `api/src/test/java/com/dossier/api/service/ent/reports/ReportScheduleCalculatorTest.java` for weekly, exact-week rollover, monthly, short-month, unscheduled, and invalid-input behavior.
- Updated `api/src/main/java/com/dossier/api/service/ent/OpsDemoSeeder.java` so seeded definitions derive `next_run_at` through the shared calculator rather than duplicating weekly/monthly date arithmetic.
- Added `ReportLibraryService`, `ReportScheduleJob`, `OrgReportsLibraryResource`, the tenant BFF routes, and the Reports Library UI. Saved reports use the existing tenant-scoped pipeline overview, allow 30/90-day parameters, run manually or hourly under `JobLeaseService`, expose run history, and create/download 24-hour CSV exports. View/manage permissions are checked at the organization scope.
- Added `org_webhook` and `org_webhook_delivery` persistence, `OrgIntegrationsResource`, the organization integrations UI, one-time SecretBox secrets, event allow-listing, HTTPS/public-DNS validation with rebinding checks, DNS-address pinning, redirects disabled, HMAC headers, 64 KiB payload cap, 5s/10s timeouts, and the documented retry ladder through DEAD/FAILED state.
- Existing audit actions now publish safe webhook domain events after commit; offer acceptance and usage-counter threshold crossings publish their corresponding events. Payload data contains identifiers and bounded projections only; audit details, resume text, rates and non-member email fields are not copied.
- Added delivery history and manual redelivery API/UI, ten-consecutive-dead failure notifications to organization-scoped integration managers, and the typed confirmation sheet for webhook deletion.
- Added focused coverage in `WebhookUrlGuardTest`, `WebhookSignatureTest`, `WebhookDeliveryJobTest`, `WebhookDispatcherTest`, `JpaMatchingUsageLedgerTest`, `OrgAuditServiceTest`, `ReportScheduleCalculatorTest`, and `ReportScheduleJobTest`.
- `javac` compilation of the new calculator passed in isolation.
- `git diff --check` passed for the working tree.
- The full API compile reached only the checkout's existing `api/src/main/java/com/dossier/api/service/ent/licenses/OrgLicenseService.java` errors for the absent `OrgLicenseCatalog` type (three errors). That unrelated baseline compile error is not changed by this slice.
- The web TypeScript check reports only pre-existing generated Next conflicts in `web/.next/types/validator.ts` and the dynamic `/_t/w/[workspace]` layout; it reports no errors in the new report or integrations files.

## Remaining verification boundary

The code is complete locally, but these runtime checks remain unclaimed: a Spring/MySQL integration run, a real external HTTPS receiver, DNS rebinding behavior against a live resolver, and a real multi-instance lease race. The current checkout's unrelated `OrgLicenseCatalog` compile break and generated Next type conflicts prevent the normal full test/typecheck commands from reaching a clean pass. No commit or push has been made.

## Comments

### 2026-12-21 — Codex

Claimed after re-reading the exact artifact card and separating artifact `6.5` from repository-only `X6.5` (Feature Usage).

### 2026-12-21 — Codex

Completed the report library, scheduled execution, webhook delivery, event production, delivery history/redelivery, and enterprise UI slices locally. The point is resolved in code; the verification boundary above remains open for the unavailable real stack and external receiver.
