package com.dossier.api.service.ent.billing;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.dossier.api.domain.ent.billing.OrgBillingAccount;
import com.dossier.api.domain.org.Organization;
import com.dossier.api.repository.ent.billing.OrgBillingAccountRepository;
import com.dossier.api.repository.org.OrganizationRepository;
import com.dossier.api.service.org.OrgAuditService;
import com.dossier.api.service.org.OrgException;
import com.dossier.api.service.org.OrgMembership;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** X6.4 billing-contact configuration. It never creates an invoice or changes an amount. */
@Service
public class OrgBillingContactsService {

    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]{1,64}@[^@\\s]+\\.[^@\\s]+$");
    private static final int MAX_CONTACTS = 10;

    public record Request(List<String> emails) {}

    public record Result(List<String> contacts) {}

    private final OrgBillingReadService read;
    private final OrgBillingAccountRepository accounts;
    private final OrganizationRepository organizations;
    private final ObjectMapper json;
    private final OrgAuditService audit;

    public OrgBillingContactsService(
        OrgBillingReadService read,
        OrgBillingAccountRepository accounts,
        OrganizationRepository organizations,
        ObjectMapper json,
        OrgAuditService audit
    ) {
        this.read = read;
        this.accounts = accounts;
        this.organizations = organizations;
        this.json = json;
        this.audit = audit;
    }

    @Transactional
    public Result update(OrgMembership me, Request request) {
        read.gate(me, OrgBillingPortalService.MANAGE);
        OrgBillingAccount account = accounts.findFirstByOrgId(me.orgId()).orElseThrow(() ->
            OrgException.coded(409, "BILLING_NOT_STARTED", "Billing has not been started for this organization yet.", java.util.Map.of())
        );
        List<String> contacts = normalize(request == null ? null : request.emails());
        try {
            account.setBillingContactsJson(json.writeValueAsString(contacts));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialize billing contacts", e);
        }
        account.setBillingEmail(contacts.isEmpty() ? null : contacts.get(0));
        account.setUpdatedAt(Instant.now());
        accounts.save(account);

        organizations.findByOrgId(me.orgId()).ifPresent(org -> syncOrganization(org, contacts));
        audit.record(me, OrgAuditService.BILLING_CONTACTS_UPDATED, OrgAuditService.TARGET_ORG, null, String.valueOf(me.orgId()), "updated " + contacts.size() + " billing contact(s)");
        return new Result(contacts);
    }

    private void syncOrganization(Organization org, List<String> contacts) {
        org.setBillingEmail(contacts.isEmpty() ? null : contacts.get(0));
        org.setUpdatedAt(Instant.now());
        organizations.save(org);
    }

    private static List<String> normalize(List<String> raw) {
        if (raw == null) return List.of();
        if (raw.size() > MAX_CONTACTS) throw OrgException.invalid("emails", "at most " + MAX_CONTACTS + " billing contacts are allowed");
        List<String> out = new ArrayList<>();
        for (String value : raw) {
            String email = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
            if (email.length() > 254 || !EMAIL.matcher(email).matches()) throw OrgException.invalid("emails", "each billing contact must be an e-mail address");
            if (out.stream().noneMatch(e -> e.equalsIgnoreCase(email))) out.add(email);
        }
        return List.copyOf(out);
    }
}
