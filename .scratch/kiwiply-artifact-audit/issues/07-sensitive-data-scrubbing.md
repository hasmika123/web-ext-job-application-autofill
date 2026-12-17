# 1.7 Sensitive-data scrubbing

Status: resolved
Triage: ready-for-human
Owner: Codex
Started: 2026-12-17

## Finding

The artifact's point 1.7 is a legitimate end-to-end gap. The repository has a shared sensitive-value detector and the resume-save API rejects sensitive values in `parsedJson`, but the live extension-to-AI path can send raw resume text or an original PDF before that persistence guard runs.

## Exact work

1. Trace PDF, DOCX, OCR, local parsing, profile-save, BYO-key AI, and server-AI paths.
2. Prove that sensitive values never reach an AI provider, persistence, telemetry, logs, or error payloads.
3. Keep the existing shared sensitive-pattern corpus as the source for the browser and API boundaries.
4. Reject or deterministically redact inputs before any AI provider call; never send an uninspectable original PDF to an AI provider.
5. Add boundary coverage for synthetic SSN, bank, tax/document, and date-of-birth values across text, DOCX, and OCR flows.

## Evidence before implementation

- `job-autofill/src/lib/parser.js` sends `text.slice(0, 18000)` to the BYO-key provider without a sensitive pass.
- The same parser sends `JAF.parserCore.cleanForLlm(text)` to server AI; `cleanForLlm` normalizes layout but does not redact sensitive values.
- `api/src/main/java/com/dossier/api/service/AiResumeParseService.java` forwards provider inputs unchanged, including `fileBase64`.
- `api/src/main/java/com/dossier/api/service/impl/ResumeServiceImpl.java` protects persisted `parsedJson`, but that is after provider input and therefore is not an AI boundary.
- `web/src/lib/profile-setup/parse.ts` already has a text-first redaction path for setup/new-resume flows; the normal AI parser still has an original-PDF fallback when extraction is garbled.

## Safety boundary

No production AI provider, account data, stored resume, or real document is used. All test inputs are synthetic. The artifact's entire “Launch and operations” section remains ignored.

## Comments

### 2026-12-17 — Codex

Source tracing found raw text and uninspectable PDF inputs crossing AI boundaries. Adding red-capable tests before applying the fix.

### 2026-12-17 — Codex — implementation

Implemented the AI, parser, structured-resume, and diagnostic-data boundaries using the existing shared sensitive-pattern corpus:

- The extension's BYO-key path redacts extracted text before the provider call, rejects the missing scrubber bridge closed, scrubs provider output, and stores only scrubbed raw text in the parsed result.
- DOCX and OCR extraction are covered by the same extension boundary. An unreadable PDF is not sent as original bytes; it falls back to a local/manual path.
- The server parser redacts text before the provider, rejects `fileBase64` before routing or adapter invocation, and scrubs provider JSON before returning it.
- The web parser and proxy are text-only for AI parsing; the original-PDF fallback was removed.
- The authenticated profile-resume create/update path now applies the shared sensitive check before persistence, closing the user-scoped API bypass. `ResumeDTO.toString()` no longer includes parsed resume content or the object key.
- Logging and provider error paths no longer emit request arguments, result payloads, exception messages, or provider response bodies.
- AI capability metadata no longer advertises file parsing for the production routes.

Verification executed:

- `npm.cmd test --workspace job-autofill` — passed; all extension suites green, including `[tracking] 100 passed`, `[parser-sensitive] 6 passed`, DOCX, OCR, account, workspace, and ATS suites.
- `npm.cmd run typecheck --workspace job-autofill` — passed.
- `./gradlew.bat test --tests com.dossier.api.service.ai.AiRouterTest --tests com.dossier.api.service.AiResumeParseServiceTest --tests com.dossier.api.service.impl.ResumeServiceImplSensitiveTest` — `BUILD SUCCESSFUL`.
- `./gradlew.bat test --tests com.dossier.api.service.privacy.SensitivePatternsTest --tests com.dossier.api.service.privacy.SensitiveTextCoverageTest` — `BUILD SUCCESSFUL`.
- Synthetic boundary tests cover SSN, date of birth, tax ID, text, DOCX, OCR, unreadable PDF, provider output, server routing, and persistence rejection. No production account, provider, or document was used.

### Residual boundary

The original uploaded file is still intentionally stored in object storage by `ResumeFileResource` and the web raw-upload route. That byte-level storage is not scanned by this point, and the extension still supports an explicit “attach raw for future reference” flow. Therefore the strictest reading of “no sensitive value reaches any persistence” is not claimed closed. Closing that separately requires a product decision: reject unscanned originals, add a server-side PDF/DOCX/OCR scanner before storage, or explicitly classify encrypted/object-store originals as an allowed user-controlled storage boundary.

## Answer

Point 1.7 is resolved for the live text/parser/AI, parsed-resume persistence, logging, telemetry/error-payload, and provider-routing boundaries. Synthetic sensitive values are redacted or rejected before those paths can expose them, and original file bytes can no longer reach an AI adapter. The intentional raw-original-file storage boundary remains documented above and needs a separate product decision before claiming that every persisted byte is scrubbed.
