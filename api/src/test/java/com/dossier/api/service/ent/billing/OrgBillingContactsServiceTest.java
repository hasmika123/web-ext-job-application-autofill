package com.dossier.api.service.ent.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.dossier.api.domain.ent.billing.OrgBillingAccount;
import com.dossier.api.domain.org.Organization;
import com.dossier.api.repository.ent.billing.OrgBillingAccountRepository;
import com.dossier.api.repository.org.OrganizationRepository;
import com.dossier.api.service.org.OrgAuditService;
import com.dossier.api.service.org.OrgMembership;
import com.dossier.api.domain.enumeration.OrgMemberStatus;
import com.dossier.api.domain.enumeration.OrgRole;
import com.dossier.api.domain.enumeration.OrgStatus;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class OrgBillingContactsServiceTest {

    private static final Long ORG = 7L;

    @Test
    void normalizesDeduplicatesAndPersistsBillingContactsWithoutChangingMoney() {
        OrgBillingReadService read = mock(OrgBillingReadService.class);
        OrgBillingAccountRepository accounts = mock(OrgBillingAccountRepository.class);
        OrganizationRepository organizations = mock(OrganizationRepository.class);
        OrgAuditService audit = mock(OrgAuditService.class);
        OrgBillingAccount account = new OrgBillingAccount();
        account.setStatus("ACTIVE");
        account.setSetupFeeAmountMinor(12345L);
        Organization organization = new Organization();
        when(accounts.findFirstByOrgId(ORG)).thenReturn(Optional.of(account));
        when(organizations.findByOrgId(ORG)).thenReturn(Optional.of(organization));

        OrgBillingContactsService service = new OrgBillingContactsService(read, accounts, organizations, new ObjectMapper(), audit);
        OrgMembership me = new OrgMembership(ORG, 5L, 2L, "felix", OrgRole.ADMIN, OrgMemberStatus.ACTIVE, OrgStatus.ACTIVE);

        OrgBillingContactsService.Result result = service.update(me, new OrgBillingContactsService.Request(List.of(" Finance@Acme.test ", "finance@acme.test", "ops@acme.test")));

        assertThat(result.contacts()).containsExactly("finance@acme.test", "ops@acme.test");
        assertThat(account.getBillingContactsJson()).isEqualTo("[\"finance@acme.test\",\"ops@acme.test\"]");
        assertThat(account.getBillingEmail()).isEqualTo("finance@acme.test");
        assertThat(account.getSetupFeeAmountMinor()).isEqualTo(12345L);
        assertThat(organization.getBillingEmail()).isEqualTo("finance@acme.test");
        verify(accounts).save(account);
        verify(organizations).save(organization);
        verify(audit).record(me, OrgAuditService.BILLING_CONTACTS_UPDATED, OrgAuditService.TARGET_ORG, null, String.valueOf(ORG), "updated 2 billing contact(s)");
    }
}
