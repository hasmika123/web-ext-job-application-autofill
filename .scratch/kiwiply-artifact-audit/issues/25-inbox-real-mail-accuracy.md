# 4.3 Inbox: real mail and accuracy

Status: claimed
Triage: needs-info
Type: research
Owner: Codex
Started: 2026-12-20

## Finding

The artifact's 4.3 finding is legitimate, but it is primarily an evidence gap rather than a
missing Gmail connector:

1. The product connects to a dedicated consumer Gmail address through Gmail IMAP at
   `imap.gmail.com:993`, using a 16-letter app password. The connection is read-only and stores
   the password encrypted; no OAuth or Workspace sign-in path exists.
2. The inbox code already has deterministic classification, application matching, numeric
   confidence, GreenMail protocol coverage, and a 27-message synthetic precision corpus.
3. The current precision corpus uses fictional companies, people, IDs, and message text. Its
   `recruiter@gmail.com` example is still an invented reply on a known application thread; it is
   not evidence from a real Gmail mailbox.
4. Existing QA documentation explicitly lists real-email classification and interview accuracy as
   unverified, and calls for a consented corpus from a dedicated test Gmail.
5. Therefore the artifact's statement that real Gmail accuracy has not been established is
   supported. The existing code tests prove behavior against controlled fixtures, not production
   mail-format accuracy or real Gmail delivery/sync behavior.

## Exact work

1. The owner must provide or create a dedicated Gmail test account. Never use a personal mailbox,
   put credentials in the repository, or paste an app password into logs or chat.
2. Enable 2-Step Verification, create a Gmail app password, and connect that account through the
   existing Inbox settings flow. The existing flow rejects non-Gmail addresses and normal Gmail
   passwords before attempting IMAP.
3. Send a controlled, consented corpus into that mailbox covering at least: application receipt,
   interview invite, rejection, assessment/offer, unknown sender, known-thread reply, untracked
   company, newsletter, and a non-job personal message. Include real ATS-originated messages from
   Greenhouse, Lever, Ashby, Workday, iCIMS, and LinkedIn if those providers are in scope.
4. Capture only redacted evidence: connection result, sync result, stored category, confidence,
   match kind, linked application, and status transition. Do not retain or publish credentials,
   private unrelated mail, full sender addresses, or sensitive body content.
5. Compare every message with an expected label and calculate precision for at least REJECTED and
   INTERVIEW. Any mismatch must become a minimized, scrubbed fixture and a regression test before
   changing a rule or threshold.
6. Re-check Gmail-specific delivery and IMAP behavior: first backfill, Sent-folder discovery,
   subsequent UID sync, duplicate prevention, and disconnect cleanup.

## Current code assessment

- `InboxService` already implements the intended Gmail-only, app-password connection contract.
- `JakartaImapGateway` already opens the configured IMAP store and classifies Gmail auth failures.
- `InboxSyncService` already reads INBOX and Sent read-only by UID, stores job-mail bodies only, and
  invokes `InboxParser` after sync.
- `MailConfidence` intentionally gives a sender/thread-only reading 80, which is exactly the
  default apply threshold. This is an explicit safety boundary, not evidence that Gmail is broken.
- `MailPrecisionTest` and `MailConfidenceTest` validate the current synthetic contract. They do not
  justify a threshold change without real-mail mismatches.

## Done looks like

- A dedicated Gmail account connects successfully through the existing UI and app-password path.
- The controlled real-mail corpus is synced without unexpected duplicates, attachment storage, or
  status changes for non-job mail.
- Expected categories, matches, confidence values, and status transitions are recorded for each
  redacted fixture.
- REJECTED and INTERVIEW precision is measured and any reproducible error has a regression test and
  a narrowly scoped fix.
- The mailbox is disconnected and its test data is removed after verification.

## Evidence checked

- Artifact point 4.3: `Inbox: real mail and accuracy`; marked open and requiring a dedicated Gmail
  account because real Gmail has not been connected.
- `api/src/main/java/com/dossier/api/service/inbox/InboxService.java`: Gmail-only validation,
  app-password validation, IMAP probe before storage, encrypted password persistence, and connect
  event.
- `api/src/main/java/com/dossier/api/service/inbox/JakartaImapGateway.java`: IMAP connection,
  Sent-folder discovery, and Gmail refusal classification.
- `api/src/main/java/com/dossier/api/service/inbox/InboxSyncService.java`: read-only INBOX/Sent UID
  sync, body retention rules, deduplication, and parser handoff.
- `api/src/main/java/com/dossier/api/service/inbox/MailConfidence.java`: explicit reading/matching
  weights and the 80-point sender/thread boundary.
- `api/src/test/java/com/dossier/api/service/inbox/MailPrecisionTest.java`: 27 synthetic messages;
  the file explicitly says all companies, people, and IDs are fictional.
- `docs/enterprise-v2/qa/REAL-GMAIL-DEMO.md`: dedicated-account preparation and controlled mail
  scenarios.
- `docs/enterprise-v2/qa/INBOX-FEATURE-STATUS.md`: real-mail classification and interview accuracy
  are listed as unverified; the next work is a consented real-email corpus and measured precision.

## Safety boundary

This ticket does not change confidence thresholds, automatically submit applications, access a
personal mailbox, or work on the artifact's ignored “Launch and operations” section. No code fix is
justified until a real-mail mismatch is reproduced from a consented, scrubbed fixture.

## Verification performed

- Focused Gradle suite passed: `MailConfidenceTest`, `MailPrecisionTest`, `MailMatcherTest`,
  `InboxParserTest`, `InboxSyncServiceTest`, and `JakartaImapGatewayTest`.
- The suite covers synthetic classification and an in-memory IMAP server; it does not establish
  real Gmail accuracy.
- No code change, commit, or push was made for 4.3.

## Comments

### 2026-12-20 — Codex

Claimed after tracing the Gmail connection path, IMAP sync, parser confidence calculation, existing
synthetic corpus, and QA gap. The next executable step requires a dedicated Gmail account and a
redacted, consented test corpus from the owner.
