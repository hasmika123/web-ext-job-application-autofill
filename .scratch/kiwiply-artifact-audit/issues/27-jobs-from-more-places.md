# 5.2 Jobs from more places

Status: claimed
Triage: needs-info
Type: research
Owner: Codex
Started: 2026-12-20

## Finding

The artifact's 5.2 finding is valid in the checkout: the nightly job-source pool can ingest only
Greenhouse, Lever, and Ashby boards. Workday and iCIMS employers cannot enter the pool through the
current seed, application-link discovery, or admin-add path.

This is a coverage gap, not a broken scheduler. The current three-source path is implemented and
its focused tests pass.

## Exact work

There are two separate pieces of work, and the second one needs an owner decision before code can
be completed:

1. Add any additional public ATS sources that have an approved, captured response contract. The
   repository's existing roadmap names Workable, SmartRecruiters, and Recruitee for this lane. For
   each source, capture a real response fixture, add its URL recognition, parser, HTTP client branch,
   seed rows, and parser/ingest tests. Do not guess field names from an application page.
2. Add the licensed aggregator that the product plan requires for broad coverage. Before this can
   be implemented, the owner must select the provider after the terms check and provide the key
   handling decision. The planned fix is an `AGGREGATOR` source type with provider attribution,
   daily/monthly quota enforcement, retention rules, and a client behind `JobBoardClient`; it must
   never scrape job pages.

## Why work is paused

The repository explicitly says “public ATS JSON APIs only, one licensed aggregator later, never
scraping.” The product plan records Adzuna as a recommendation only, after a terms check, and says
the user supplies the provider and key. Implementing an Adzuna, Workday, or iCIMS client now would
therefore invent an external contract, credential policy, and legal/source decision that is not in
the checkout.

## Done looks like

- The selected additional ATS sources have captured response fixtures and deterministic parser
  tests.
- The selected licensed aggregator is recorded in the roadmap with its terms, key handling, cost,
  attribution, and retention decision.
- Aggregator rows are stored as a distinct source type, enforce the configured quota, and stop
  cleanly when rate-limited or exhausted.
- Search and matching see normalized postings from the new sources without scraping, duplicate
  postings are still deduplicated, and existing source failure handling remains intact.
- No provider key or external job-page HTML is committed to the repository.

## Evidence checked

- Artifact point 5.2: “Only Greenhouse, Lever and Ashby boards (217 companies); Workday and iCIMS
  employers never appear.”
- `api/src/main/java/com/dossier/api/service/jobs/JobBoardParsers.java:35-38`: the supported ATS
  set is exactly `greenhouse`, `lever`, and `ashby`.
- `api/src/main/java/com/dossier/api/service/jobs/HttpJobBoardClient.java:52-77`: the HTTP client
  has exactly three ATS branches and rejects every other value.
- `api/src/main/java/com/dossier/api/service/jobs/JobSourceService.java:129`: admin adds reject
  every ATS outside the same three-value set.
- `api/src/main/java/com/dossier/api/service/jobs/JobBoardUrls.java:45-53`: application-link
  discovery recognizes only the three hosted board families.
- `api/src/main/resources/config/job-sources.csv:1`: the seed is explicitly the Greenhouse,
  Lever, and Ashby list.
- `docs/design/admin/job-source-operations.md:3,20-21`: the source boundary is public ATS JSON,
  with one licensed aggregator later and no scraping; the source-type decision reserves
  `AGGREGATOR` for the selected provider.
- `docs/APP-E2E-PLAN.md:257,264-266,706`: the aggregator is an external dependency, the lane is
  decision-gated, and Adzuna is only the recommended default after a terms check.
- `docs/roadmap/areas/user.json:1118-1146`: the planned U4.4 work requires captured fixtures for
  Workable, SmartRecruiters, and Recruitee plus an aggregator client, with the provider and cost
  recorded before merge.

## Verification performed

- Passed: `api\\gradlew.bat test --tests com.dossier.api.service.jobs.JobBoardParsersTest
  --tests com.dossier.api.service.jobs.JobBoardUrlsTest --tests
  com.dossier.api.service.jobs.JobIngestServiceTest --tests
  com.dossier.api.service.jobs.JobSourceServiceTest`
- No production code was changed for 5.2 because the source/provider contract is not authorized or
  evidenced yet.

## Blocker for continuation

Please choose the licensed provider (the plan recommends Adzuna after a terms check) and confirm
where its key may be stored. Once that is decided, the aggregator source-type implementation can
be built and tested. If the intended scope is only the non-aggregator ATS lane, provide or approve
captured Workable, SmartRecruiters, and Recruitee response fixtures first.

## Comments

### 2026-12-20 — Codex

Confirmed the artifact claim against the source, URL discovery, admin validation, seed file, and
focused tests. The ticket is held at the provider/fixture decision boundary; no speculative
adapter or scraping path was added.
