package com.dossier.api.service.ent.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.dossier.api.service.org.OrgMembership;
import com.dossier.api.domain.enumeration.OrgMemberStatus;
import com.dossier.api.domain.enumeration.OrgRole;
import com.dossier.api.domain.enumeration.OrgStatus;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class ContractSummaryPdfTest {

    @Test
    void generatesAServerOwnedPdfContainingTheContractSummary() {
        OrgBillingReadService read = mock(OrgBillingReadService.class);
        OrgMembership me = new OrgMembership(7L, 5L, 2L, "felix", OrgRole.ADMIN, OrgMemberStatus.ACTIVE, OrgStatus.ACTIVE);
        OrgBillingReadService.ContractSummary contract = new OrgBillingReadService.ContractSummary(
            "Acme 2026", "AC-26", "ACTIVE", Instant.parse("2026-01-01T00:00:00Z"), null, "MONTH"
        );
        when(read.billing(me)).thenReturn(new OrgBillingReadService.Billing(
            "Acme", "ACTIVE", true, null, null, contract, List.of("finance@acme.test"), "Taxes aren't calculated yet."
        ));

        byte[] pdf = new ContractSummaryPdf(read).generate(me);
        String source = new String(pdf, StandardCharsets.ISO_8859_1);

        assertThat(source).startsWith("%PDF-1.4");
        assertThat(source).contains("xref", "KIWIPLY CONTRACT SUMMARY", "Organization: Acme", "Contract: Acme 2026", "Reference: AC-26", "Ends: No end date");
        assertThat(source).endsWith("%%EOF\n");
    }
}
