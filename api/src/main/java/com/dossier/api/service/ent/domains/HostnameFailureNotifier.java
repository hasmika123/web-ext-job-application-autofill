package com.dossier.api.service.ent.domains;

import com.dossier.api.domain.ent.OrgHostname;
import com.dossier.api.domain.enumeration.NotificationKind;
import com.dossier.api.domain.enumeration.OrgMemberStatus;
import com.dossier.api.domain.enumeration.PermissionScope;
import com.dossier.api.domain.org.Organization;
import com.dossier.api.repository.org.OrgMemberRepository;
import com.dossier.api.repository.org.OrganizationRepository;
import com.dossier.api.service.MailService;
import com.dossier.api.service.NotificationService;
import com.dossier.api.service.TenantMailBrand;
import com.dossier.api.service.ent.AccountOnboardingNotices;
import com.dossier.api.service.ent.TenantUrls;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Tells every active holder of {@code domains.manage} when a live custom-domain check enters a failing state.
 * The state transition supplies the dedupe boundary: one notice per continuous DNS failure and one per certificate failure,
 * rather than one email for every scheduled probe.
 */
@Service
public class HostnameFailureNotifier {

    private static final Logger LOG = LoggerFactory.getLogger(HostnameFailureNotifier.class);
    private static final String PERMISSION = "domains.manage";

    private final OrgMemberRepository members;
    private final OrganizationRepository organizations;
    private final NotificationService notifications;
    private final MailService mail;
    private final AccountOnboardingNotices onboarding;
    private final TenantUrls tenantUrls;

    public HostnameFailureNotifier(
        OrgMemberRepository members,
        OrganizationRepository organizations,
        NotificationService notifications,
        MailService mail,
        AccountOnboardingNotices onboarding,
        TenantUrls tenantUrls
    ) {
        this.members = members;
        this.organizations = organizations;
        this.notifications = notifications;
        this.mail = mail;
        this.onboarding = onboarding;
        this.tenantUrls = tenantUrls;
    }

    public void dnsFailure(OrgHostname hostname, String code, Instant failedAt) {
        if (hostname == null) return;
        afterCommit(() -> publish(hostname.getOrgId(), hostname.getId(), hostname.getHostname(), "DNS check failed", "DNS checks for " + hostname.getHostname() + " are failing (" + safe(code) + "). Fix the records before the address is suspended.", "dns:" + failedAt));
    }

    public void certificateFailure(OrgHostname hostname, String reason, Instant failedAt) {
        if (hostname == null) return;
        afterCommit(() -> publish(hostname.getOrgId(), hostname.getId(), hostname.getHostname(), "Certificate failed", "The certificate for " + hostname.getHostname() + " could not be issued (" + safe(reason) + "). Check the DNS-only and CAA guidance, then retry.", "certificate:" + failedAt));
    }

    private void publish(Long orgId, Long hostnameId, String host, String title, String body, String event) {
        if (orgId == null || hostnameId == null || host == null) return;
        try {
            String link = tenantUrls.workspaceLink(orgId, "/w/admin/domains");
            String primaryHost = tenantUrls.liveHost(orgId);
            TenantMailBrand brand = onboarding.brandFor(orgId, primaryHost);
            String orgName = organizations.findByOrgId(orgId).map(this::displayName).orElse("Your organization");
            String dedupe = "domain-failure:" + hostnameId + ":" + event;
            for (var member : members.findByOrgIdAndPermissionKeyAndScopeAndStatus(orgId, PERMISSION, PermissionScope.ORG, OrgMemberStatus.ACTIVE)) {
                Long userId = member.getUserId();
                if (userId == null) continue;
                notifications.publish(
                    NotificationKind.ORG_DOMAIN,
                    userId,
                    new NotificationService.Payload(
                        title,
                        body,
                        link,
                        null,
                        "domain:" + hostnameId,
                        dedupe,
                        null,
                        true,
                        (user, absoluteLink) -> mail.sendOrganizationNotificationEmail(user, orgName, brand, NotificationKind.ORG_DOMAIN.title(), title, body, absoluteLink)
                    )
                );
            }
        } catch (RuntimeException e) {
            LOG.warn("Domain failure notice could not be recorded ({})", e.getClass().getSimpleName());
        }
    }

    private String displayName(Organization org) {
        return org.getDisplayName() != null && !org.getDisplayName().isBlank() ? org.getDisplayName() : org.getName();
    }

    private static String safe(String value) {
        return value == null || value.isBlank() ? "unknown" : value.length() > 80 ? value.substring(0, 80) : value;
    }

    private static void afterCommit(Runnable task) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            task.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                task.run();
            }
        });
    }
}
