# 6.4 Billing & Invoices page

Status: completed-locally
Triage: ready-for-human
Type: task
Owner: Codex
Started: 2026-12-21
Completed: 2026-12-21

## Finding

The artifact defines X6.4 as Finance's tenant billing page: Account, Invoices, Contract and Contacts tabs; invoice line snapshots with PDF links; a server-generated contract summary PDF; contacts autosave with undo; and a setup-fee card while the fee is unpaid. The source requirements are `docs/enterprise-v2/07-backlog.md:3730-3774` and `docs/enterprise-v2/28-billing-pages-ux.md:101-107`.

Before this slice, the existing billing page had Account, Invoices and Contract skeletons, but it had no contacts endpoint/UI, no invoice PDF projection, no contract-summary PDF route, and no page-level unpaid setup-fee state.

## Implemented locally

- `BillingPage` now exposes the four artifact tabs, uses the existing `@kiwiply/ui` tabs/buttons/pills/table primitives, shows invoice PDF links, labels PRORATION and CREDIT lines, offers the server contract-summary download, and renders the setup-fee card as the whole page while the fee is unpaid.
- `ContactsTab` uses the shared `ChipInput`, autosaves through `PUT /api/orgs/{orgId}/billing/contacts`, shows inline save state, and offers the existing undo-toast pattern. The route is gated by `billing.manage`; the read page remains `billing.view`.
- `OrgBillingReadService` projects persisted contacts and Stripe invoice PDF URLs with old-account fallback to the existing billing email. `OrgInvoiceComposer` and `OrgInvoiceWebhookHandler` preserve Stripe's `pdfUrl` in the invoice mirror.
- `ContractSummaryPdf` generates a server-owned PDF from the active contract rows; no uploaded document or client-generated money is used.
- The additive Liquibase change set adds `billing_contacts_json` and `invoice_pdf_url`, because the current schema had no durable columns for the two artifact fields. This is an implementation detail to confirm against the artifact's “Database changes: None” note.
- Added focused regression coverage for the contacts write, invoice PDF projection, contract PDF bytes and the billing UI states.

## Verification

- API `compileJava`: passed.
- Focused API tests (`OrgBillingReadServiceTest`, `OrgBillingResourceIT`): passed.
- New backend tests (`OrgBillingContactsServiceTest`, `ContractSummaryPdfTest`): passed.
- Focused frontend tests (`BillingPages.test.tsx`): **11 passed**.
- Web TypeScript check: passed.
- ESLint on the changed billing files: passed.
- `git diff --check`: passed; only existing LF/CRLF normalization warnings were emitted.

## Boundary

The page slice is code-complete locally, but the artifact lists X6.12 as a dependency. The actual unpaid setup-fee actions (`Pay by card` / `Request an invoice`) were not invented here because this checkout has no tenant `POST /billing/setup-fee`, `SetupFeeService`, or Stripe one-time setup-fee gateway method. They remain X6.12 work. The existing payment-method read is the repository's display mirror (`org_payment_method`); the UX note saying “from Stripe, never stored” is inconsistent with `docs/enterprise-v2/billing-data-foundation.md:21,100` and requires an owner decision before changing the Stripe seam.

Browser/Playwright snapshots, live Stripe calls and Docker-backed Liquibase execution were not run in this turn. No commit or push was made; the checkout contains earlier unrelated uncommitted work.

## Comments

### 2026-12-21 — Codex

X6.4 is ready for human/browser review. X6.12 activation and X6.14 webhook dependencies remain separate points.
