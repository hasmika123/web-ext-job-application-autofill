package com.dossier.api.web.rest.ent;

import com.dossier.api.service.DemoGuard;
import com.dossier.api.service.ent.billing.ContractSummaryPdf;
import com.dossier.api.service.ent.billing.OrgBillingContactsService;
import com.dossier.api.service.ent.billing.OrgBillingPortalService;
import com.dossier.api.service.ent.billing.OrgBillingReadService;
import com.dossier.api.service.ent.billing.OrgUsageReadService;
import com.dossier.api.service.org.OrgMembership;
import com.dossier.api.web.rest.org.OrgPermissionRequired;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The organization billing pages, read-only (docs/enterprise-v2/ORG-BILLING-BUILD.md step 1a): Subscription Overview, Billing &amp; Invoices and Feature
 * Usage. Nothing here writes or calls Stripe. The {@code billing} module ({@code flag.enterprise.billing}) must be on for the organization; without it,
 * or without {@code billing.view} / {@code usage.view}, every route is the generic 404.
 */
@RestController("entOrgBillingResource")
@RequestMapping("/api/orgs/{orgId}")
@Tag(name = "Organization billing")
public class OrgBillingResource {

    private final OrgBillingReadService billing;
    private final OrgUsageReadService usage;
    private final OrgBillingPortalService portal;
    private final OrgBillingContactsService contacts;
    private final ContractSummaryPdf contractPdf;
    private final DemoGuard demoGuard;

    public OrgBillingResource(
        OrgBillingReadService billing,
        OrgUsageReadService usage,
        OrgBillingPortalService portal,
        OrgBillingContactsService contacts,
        ContractSummaryPdf contractPdf,
        DemoGuard demoGuard
    ) {
        this.billing = billing;
        this.usage = usage;
        this.portal = portal;
        this.contacts = contacts;
        this.contractPdf = contractPdf;
        this.demoGuard = demoGuard;
    }

    @Operation(summary = "Subscription Overview", description = "billing.view. Consultants, licensed, unlicensed; monthly recurring (null = price not set); next invoice; licences and add-ons ending; contract; overdue invoices; status SETUP until a billing account exists.")
    @GetMapping("/billing/overview")
    @OrgPermissionRequired
    public OrgBillingReadService.Overview overview(@RequestAttribute(OrgPermissionRequired.MEMBERSHIP_ATTRIBUTE) OrgMembership me) {
        return billing.overview(me);
    }

    @Operation(summary = "Billing account", description = "billing.view. Account (status, currency, collection method, cycle, period), payment method on file (brand and last 4 only), contract, whether Stripe is connected.")
    @GetMapping("/billing")
    @OrgPermissionRequired
    public OrgBillingReadService.Billing account(@RequestAttribute(OrgPermissionRequired.MEMBERSHIP_ATTRIBUTE) OrgMembership me) {
        return billing.billing(me);
    }

    @Operation(summary = "Invoices", description = "billing.view. Newest first, 25 a page; status filter DRAFT, OPEN, PAID, VOID or UNCOLLECTIBLE. estimate = a LOCAL record (no money moved).")
    @GetMapping("/billing/invoices")
    @OrgPermissionRequired
    public OrgBillingReadService.InvoicePage invoices(
        @RequestAttribute(OrgPermissionRequired.MEMBERSHIP_ATTRIBUTE) OrgMembership me,
        @RequestParam(required = false) String status,
        @RequestParam(defaultValue = "0") int page
    ) {
        return billing.invoices(me, status, page);
    }

    @Operation(summary = "One invoice", description = "billing.view. The invoice with its lines and payments. 404 for another organization's invoice.")
    @GetMapping("/billing/invoices/{invoiceId}")
    @OrgPermissionRequired
    public OrgBillingReadService.InvoiceDetail invoice(@RequestAttribute(OrgPermissionRequired.MEMBERSHIP_ATTRIBUTE) OrgMembership me, @PathVariable Long invoiceId) {
        return billing.invoice(me, invoiceId);
    }

    @Operation(summary = "Feature usage for a month", description = "usage.view. Per licensed consultant: AI budget used in percent (current month, when the licence carries AI), job-match views, interview-prep sessions, applications tracked; totals per feature. period = YYYY-MM within the last 12 months (default: this month).")
    @GetMapping("/usage")
    @OrgPermissionRequired
    public OrgUsageReadService.Usage usage(@RequestAttribute(OrgPermissionRequired.MEMBERSHIP_ATTRIBUTE) OrgMembership me, @RequestParam(required = false) String period) {
        return usage.usage(me, period);
    }

    @Operation(summary = "Feature usage by month", description = "usage.view. The organization's totals per month, oldest first, ending with this month (1 to 12 months, default 6).")
    @GetMapping("/usage/history")
    @OrgPermissionRequired
    public OrgUsageReadService.History history(@RequestAttribute(OrgPermissionRequired.MEMBERSHIP_ATTRIBUTE) OrgMembership me, @RequestParam(defaultValue = "6") int months) {
        return usage.history(me, months);
    }

    @Operation(summary = "Open the billing portal", description = "billing.manage (module billing). Answers {url}: a Stripe billing portal session for the organization's own customer that comes back to Billing & Invoices. 409 BILLING_NOT_CONNECTED until billing has been started with Stripe; 502 BILLING_PROVIDER. Audit BILLING_PORTAL.")
    @PostMapping("/billing/portal")
    @OrgPermissionRequired
    public OrgBillingPortalService.Portal portal(@RequestAttribute(OrgPermissionRequired.MEMBERSHIP_ATTRIBUTE) OrgMembership me) {
        demoGuard.assertNotDemo();
        return portal.open(me);
    }

    @Operation(summary = "Update billing contacts", description = "billing.manage. Replaces the organization's billing email list. This is configuration only; it never creates or changes an invoice.")
    @PutMapping("/billing/contacts")
    @OrgPermissionRequired
    public OrgBillingContactsService.Result contacts(
        @RequestAttribute(OrgPermissionRequired.MEMBERSHIP_ATTRIBUTE) OrgMembership me,
        @RequestBody(required = false) OrgBillingContactsService.Request body
    ) {
        demoGuard.assertNotDemo();
        return contacts.update(me, body);
    }

    @Operation(summary = "Download contract summary", description = "billing.view. Generates a PDF from the organization's current contract rows; no uploaded document is used.")
    @GetMapping(value = "/billing/contract/summary.pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    @OrgPermissionRequired
    public ResponseEntity<byte[]> contractSummary(@RequestAttribute(OrgPermissionRequired.MEMBERSHIP_ATTRIBUTE) OrgMembership me) {
        byte[] pdf = contractPdf.generate(me);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_PDF);
        headers.setContentDisposition(ContentDisposition.attachment().filename("contract-summary.pdf").build());
        return ResponseEntity.ok().headers(headers).body(pdf);
    }
}
