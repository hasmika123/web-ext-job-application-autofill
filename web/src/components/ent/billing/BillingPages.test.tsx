// @vitest-environment jsdom
import { act, cleanup, fireEvent, render, screen } from "@testing-library/react";
import { ToastProvider } from "@kiwiply/ui";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import SubscriptionOverviewPage from "./SubscriptionOverviewPage";
import BillingPage from "./BillingPage";
import UsagePage from "./UsagePage";

const setupOverview = {
  orgName: "Aaruna",
  status: "SETUP",
  billingConnected: false,
  currency: "USD",
  tiles: { consultants: 3, licensed: 2, unlicensed: 1 },
  monthlyRecurringMinor: null,
  priceSet: false,
  nextInvoiceOn: null,
  nextInvoiceEstimateMinor: null,
  estimate: true,
  ending: [{ consultantId: 21, name: "Anika Rao", what: "Licence", endsAt: "2026-11-30T00:00:00Z" }],
  contract: null,
  overdue: null,
  taxNote: "Taxes aren't calculated yet.",
};
const billing = {
  orgName: "Acme",
  status: "ACTIVE",
  billingConnected: false,
  account: { status: "ACTIVE", currency: "USD", collectionMethod: "SEND_INVOICE", billingCycle: "MONTH", periodStart: "2026-11-01", periodEnd: "2026-11-30", nextInvoiceOn: "2026-12-01", paidThroughOn: "2026-11-30", source: "LOCAL", billingEmail: "ap@acme.test", setupFeeStatus: "WAIVED", setupFeeAmountMinor: null },
  paymentMethod: { kind: "CARD", brand: "visa", last4: "4242", expMonth: 4, expYear: 2029 },
  contract: { name: "Acme 2026", reference: "AC-26", status: "ACTIVE", startsAt: "2026-01-01T00:00:00Z", endsAt: null, billingInterval: "MONTH" },
  contacts: ["ap@acme.test"],
  taxNote: "Taxes aren't calculated yet.",
};
const invoices = {
  rows: [{ id: 41, number: "ACME-0041", kind: "RECURRING", periodStart: "2026-10-01", periodEnd: "2026-10-31", issueDate: "2026-11-01", dueDate: "2026-11-05", status: "OPEN", amountMinor: 127449, amountPaidMinor: 0, currency: "USD", estimate: true, overdue: true, payUrl: "https://invoice.stripe.test/pay/41", invoicePdfUrl: "https://invoice.stripe.test/pdf/41" }],
  page: 0,
  size: 25,
  total: 1,
};
const invoice = {
  invoice: invoices.rows[0],
  description: "October",
  lines: [{ kind: "BASE_LICENSE", description: "Base licence", detail: null, quantity: 3, unitAmountMinor: 1499, amountMinor: 4497 }],
  payments: [],
};
const usage = {
  period: "2026-11",
  current: true,
  resetsOn: "2026-12-01",
  consultants: [{ consultantId: 21, name: "Anika Rao", aiBudgetPercent: 42, matchViews: 7, prepSessions: 2, applications: 3, counters: [] }],
  features: [{ key: "match_views", label: "Job-match views", used: 7, allowance: null, consultants: 1 }],
  aiBudgetPercent: 35,
};
const history = { months: [{ period: "2026-10", matchViews: 1, prepSessions: 0, applications: 0, counted: 0 }, { period: "2026-11", matchViews: 7, prepSessions: 2, applications: 3, counted: 0 }] };

let urls: string[];
let overview: unknown;
let account: unknown;
beforeEach(() => {
  urls = [];
  overview = setupOverview;
  account = billing;
  vi.stubGlobal(
    "fetch",
    vi.fn(async (url: string) => {
      urls.push(url);
      let json: unknown = {};
      if (url.endsWith("/billing/overview")) json = overview;
      else if (url.endsWith("/billing/portal")) json = { url: "https://billing.stripe.test/p/session" };
      else if (url.endsWith("/billing/contacts")) json = { contacts: ["finance@acme.test"] };
      else if (url.endsWith("/billing")) json = account;
      else if (url.includes("/billing/invoices/41")) json = invoice;
      else if (url.includes("/billing/invoices")) json = invoices;
      else if (url.includes("/usage/history")) json = history;
      else if (url.includes("/usage")) json = usage;
      return { ok: true, status: 200, json: async () => json } as Response;
    }),
  );
});
afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
});

const settle = () => act(async () => {});

/** ORG-BILLING-BUILD.md step 1a: the three billing pages draw the API's answer and never invent money. */
describe("Subscription Overview", () => {
  it("says billing is being set up, counts licences and shows 'Price not set' instead of $0", async () => {
    render(<SubscriptionOverviewPage orgId={2} />);
    await settle();
    expect(urls[0]).toBe("/api/orgs/2/billing/overview");
    expect(document.querySelector("[data-billing-setup]")?.textContent).toMatch(/nothing is billed yet/);
    expect(document.querySelector("[data-billing-recurring]")?.textContent).toBe("Price not set");
    expect(screen.getByText(/Licence ends · Anika Rao/)).toBeTruthy();
    expect(document.querySelector("[data-billing-next]")?.textContent).toMatch(/billing isn't connected/);
    expect(screen.queryByText("$0.00")).toBeNull();
  });

  it("an overdue invoice shows the warning and the recurring amount is money", async () => {
    overview = { ...setupOverview, status: "PAST_DUE", monthlyRecurringMinor: 127449, priceSet: true, nextInvoiceOn: "2026-12-01", nextInvoiceEstimateMinor: 127449, overdue: { invoices: 1, amountMinor: 5000, oldestDueOn: "2026-11-05" } };
    render(<SubscriptionOverviewPage orgId={2} />);
    await settle();
    expect(screen.getByRole("alert").textContent).toMatch(/One invoice is overdue: \$50\.00, due since Nov 5, 2026/);
    expect(document.querySelector("[data-billing-pause]")).toBeNull();
    expect(document.querySelector("[data-billing-recurring]")?.textContent).toBe("$1,274.49 / month");
    expect(document.querySelector("[data-billing-next]")?.textContent).toMatch(/~\$1,274\.49/);
  });
});

describe("Subscription Overview: a paused organization (step 3b)", () => {
  it("says the add-ons are paused since the pause date and that everything else keeps working", async () => {
    overview = { ...setupOverview, status: "PAST_DUE", overdue: { invoices: 1, amountMinor: 5000, oldestDueOn: "2026-11-05" }, featuresPausedFrom: "2026-11-01" };
    render(<SubscriptionOverviewPage orgId={2} />);
    await settle();
    expect(document.querySelector("[data-billing-pause]")?.textContent).toMatch(/are paused since Nov 1, 2026 .*Everything else keeps working/);
  });
});

describe("Billing & Invoices", () => {
  it("shows the account, only brand and last 4 of the card, and a disabled portal until Stripe is connected", async () => {
    render(<BillingPage orgId={2} />);
    await settle();
    expect(screen.getByText("An invoice each period, paid within 15 days")).toBeTruthy();
    expect(screen.getByText("Visa ending 4242, expires 04/2029")).toBeTruthy();
    const portal = document.querySelector<HTMLButtonElement>("[data-billing-portal]")!;
    expect(portal.disabled).toBe(true);
    expect(portal.textContent).toBe("Billing isn't connected yet");
  });

  it("once Stripe bills the organization the portal opens; the account shows where invoices go and the setup fee", async () => {
    account = { ...billing, billingConnected: true };
    const assign = vi.fn();
    vi.stubGlobal("location", { ...window.location, assign });
    render(<BillingPage orgId={2} />);
    await settle();
    expect(screen.getByText("ap@acme.test")).toBeTruthy();
    expect(screen.getByText("Waived")).toBeTruthy();
    const portal = document.querySelector<HTMLButtonElement>("[data-billing-portal]")!;
    expect(portal.disabled).toBe(false);
    fireEvent.click(portal);
    await settle();
    expect(urls).toContain("/api/orgs/2/billing/portal");
    expect(assign).toHaveBeenCalledWith("https://billing.stripe.test/p/session");
  });

  it("lists invoices as estimates, marks an overdue one and opens its lines", async () => {
    render(<BillingPage orgId={2} />);
    await settle();
    fireEvent.click(screen.getByRole("tab", { name: "Invoices" }));
    await settle();
    expect(urls).toContain("/api/orgs/2/billing/invoices?page=0");
    expect(screen.getByText(/Issued Nov 1, 2026 · Estimate/)).toBeTruthy();
    expect(screen.getByText("Overdue since Nov 5, 2026")).toBeTruthy();
    const pay = document.querySelector<HTMLAnchorElement>("[data-invoice-pay='41']")!;
    expect(pay.href).toBe("https://invoice.stripe.test/pay/41");
    expect(pay.target).toBe("_blank");
    expect(document.querySelector<HTMLAnchorElement>("[data-invoice-pdf='41']")?.href).toBe("https://invoice.stripe.test/pdf/41");
    fireEvent.click(document.querySelector("[data-invoice-open='41']")!);
    await settle();
    expect(document.querySelector("[data-invoice-lines]")?.textContent).toMatch(/Base licence · 3 × \$14\.99\$44\.97/);
  });

  it("the contract tab names the contract", async () => {
    render(<BillingPage orgId={2} />);
    await settle();
    fireEvent.click(screen.getByRole("tab", { name: "Contract" }));
    expect(screen.getByText("Acme 2026")).toBeTruthy();
    expect(screen.getByText("No end date")).toBeTruthy();
    expect(screen.getByRole("link", { name: "Download summary" }).getAttribute("href")).toBe("/api/orgs/2/billing/contract/summary.pdf");
  });

  it("autosaves billing contacts through the contacts endpoint", async () => {
    render(
      <ToastProvider>
        <BillingPage orgId={2} />
      </ToastProvider>,
    );
    await settle();
    fireEvent.click(screen.getByRole("tab", { name: "Contacts" }));
    const input = screen.getByLabelText("Billing email addresses");
    fireEvent.change(input, { target: { value: "finance@acme.test" } });
    fireEvent.keyDown(input, { key: "Enter", code: "Enter" });
    await settle();
    expect(urls).toContain("/api/orgs/2/billing/contacts");
    expect(document.querySelector("[data-billing-contacts-status]")?.textContent).toContain("Saved");
  });

  it("shows the setup-fee card while the fee is unpaid", async () => {
    account = { ...billing, account: { ...billing.account, setupFeeStatus: "OWED", setupFeeAmountMinor: 49900 } };
    render(<BillingPage orgId={2} />);
    await settle();
    expect(document.querySelector("[data-billing-setup-fee]")?.textContent).toMatch(/Finish setting up billing/);
    expect(document.querySelector("[data-billing-setup-fee-status]")?.textContent).toMatch(/ap@acme.test/);
  });
});

describe("Feature Usage", () => {
  it("shows each consultant's real counts and the AI budget as a percent, then the history", async () => {
    render(<UsagePage orgId={2} now={new Date("2026-11-11T10:00:00Z")} />);
    await settle();
    expect(urls[0]).toBe("/api/orgs/2/usage?period=2026-11");
    const row = document.querySelector("[data-usage-row='21']")!;
    expect(row.textContent).toMatch(/42% used/);
    expect(row.textContent).toMatch(/7/);
    expect(row.textContent).not.toMatch(/\$/);
    const org = document.querySelector("[data-usage-org-ai]")!;
    expect(org.textContent).toMatch(/used 35% of this month's AI budget/);
    expect(org.textContent).not.toMatch(/\$/);
    fireEvent.click(screen.getByRole("tab", { name: "History" }));
    await settle();
    expect(urls).toContain("/api/orgs/2/usage/history?months=6");
    expect(document.querySelector("[data-usage-history]")?.textContent).toMatch(/November 2026/);
  });

  it("another month is asked for by its period", async () => {
    render(<UsagePage orgId={2} now={new Date("2026-11-11T10:00:00Z")} />);
    await settle();
    fireEvent.click(screen.getByLabelText("Month"));
    fireEvent.click(screen.getByRole("option", { name: "October 2026" }));
    await settle();
    expect(urls).toContain("/api/orgs/2/usage?period=2026-10");
  });
});
