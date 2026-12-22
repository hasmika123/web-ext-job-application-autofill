package com.dossier.api.service.ent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dossier.api.domain.ent.AdminBreakGlassGrant;
import com.dossier.api.domain.User;
import com.dossier.api.domain.enumeration.OrgMemberStatus;
import com.dossier.api.domain.enumeration.OrgRole;
import com.dossier.api.domain.org.OrgMember;
import com.dossier.api.domain.org.Organization;
import com.dossier.api.repository.ent.AdminBreakGlassGrantRepository;
import com.dossier.api.repository.ent.OrgHostnameRepository;
import com.dossier.api.repository.ent.billing.OrgModuleLicenseRepository;
import com.dossier.api.repository.ent.billing.UsageCounterRepository;
import com.dossier.api.repository.UserRepository;
import com.dossier.api.repository.org.OrgAuditEventRepository;
import com.dossier.api.repository.org.OrgMemberRepository;
import com.dossier.api.repository.org.OrganizationRepository;
import com.dossier.api.security.AuthoritiesConstants;
import com.dossier.api.service.AdminAuditService;
import com.dossier.api.service.AdminMfaService;
import com.dossier.api.service.MailService;
import com.dossier.api.service.org.OrgAuditService;
import com.dossier.api.service.org.OrgException;
import com.dossier.api.service.settings.SettingsService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

class AdminBreakGlassServiceTest {

    private static final Long ORG = 7L;
    private static final Instant NOW = Instant.parse("2026-12-21T10:00:00Z");

    private final AdminBreakGlassGrantRepository grants = mock(AdminBreakGlassGrantRepository.class);
    private final OrganizationRepository organizations = mock(OrganizationRepository.class);
    private final AdminOrgService adminOrganizations = mock(AdminOrgService.class);
    private final OrgMemberRepository members = mock(OrgMemberRepository.class);
    private final OrgHostnameRepository hostnames = mock(OrgHostnameRepository.class);
    private final OrgModuleLicenseRepository licenses = mock(OrgModuleLicenseRepository.class);
    private final UsageCounterRepository usageCounters = mock(UsageCounterRepository.class);
    private final OrgAuditEventRepository orgAuditEvents = mock(OrgAuditEventRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final MailService mail = mock(MailService.class);
    private final AdminMfaService adminMfa = mock(AdminMfaService.class);
    private final AdminAuditService adminAudit = mock(AdminAuditService.class);
    private final OrgAuditService orgAudit = mock(OrgAuditService.class);
    private final SettingsService settings = mock(SettingsService.class);
    private final ObjectMapper mapper = new ObjectMapper();
    private final AtomicReference<AdminBreakGlassGrant> active = new AtomicReference<>();
    private AdminBreakGlassService service;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.getContext().setAuthentication(
            UsernamePasswordAuthenticationToken.authenticated(
                "support-admin",
                "n/a",
                List.of(new SimpleGrantedAuthority(AuthoritiesConstants.ADMIN), new SimpleGrantedAuthority(AuthoritiesConstants.SUPPORT_ACCESS))
            )
        );
        when(organizations.findByOrgId(ORG)).thenReturn(Optional.of(new Organization()));
        when(settings.getInt(anyString())).thenReturn(15);
        when(grants.findActive(anyString(), eq(ORG), any(Instant.class))).thenAnswer(invocation -> {
            AdminBreakGlassGrant grant = active.get();
            Instant now = invocation.getArgument(2);
            return Optional.ofNullable(grant).filter(g -> g.getRevokedAt() == null && g.getExpiresAt().isAfter(now));
        });
        when(grants.saveAndFlush(any(AdminBreakGlassGrant.class))).thenAnswer(invocation -> {
            AdminBreakGlassGrant saved = invocation.getArgument(0);
            if (saved.getId() == null) saved.setId(91L);
            active.set(saved);
            return saved;
        });
        when(adminMfa.verifyStepUp(eq("support-admin"), anyString(), anyString())).thenReturn(Optional.of(new AdminMfaService.VerifiedClaims("support-admin", AuthoritiesConstants.ADMIN, null)));
        Organization organization = organizations.findByOrgId(ORG).orElseThrow();
        organization.setId(ORG);
        organization.setName("Acme Staffing");
        when(settings.getBool(anyString())).thenReturn(false);
        service = new AdminBreakGlassService(grants, organizations, adminOrganizations, members, hostnames, licenses, usageCounters, orgAuditEvents, users, mail, adminMfa, adminAudit, orgAudit, settings, mapper, "");
        service.setClock(Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void grantsOnlyAfterFreshMfaAndAuditsTheGrant() {
        AdminBreakGlassService.GrantView view = service.grant(
            ORG,
            "Investigate a customer-visible authentication failure",
            Set.of("org-summary", "members"),
            "step-up-token",
            "123456"
        );

        assertThat(view.id()).isEqualTo(91L);
        assertThat(view.expiresAt()).isEqualTo(NOW.plusSeconds(15 * 60L));
        assertThat(view.projections()).containsExactlyInAnyOrder("org-summary", "members");
        verify(adminMfa).verifyStepUp("support-admin", "step-up-token", "123456");
        verify(adminAudit).record(eq(AdminAuditService.BREAK_GLASS_GRANT), eq(AdminAuditService.TARGET_BREAK_GLASS), eq("91"), anyString(), anyString());
        verify(orgAudit).record(
            eq(ORG),
            eq("support-admin"),
            eq(null),
            eq(OrgAuditService.ADMIN_BREAK_GLASS_GRANT),
            eq(AdminAuditService.TARGET_BREAK_GLASS),
            eq(null),
            eq("91"),
            anyString(),
            eq(null),
            eq(null),
            eq(null),
            eq("HIGH")
        );
    }

    @Test
    void refusesShortReasonsAndUnknownProjectionsBeforeConsumingMfa() {
        assertThatThrownBy(() -> service.grant(ORG, "too short", Set.of("org-summary"), "token", "123456"))
            .isInstanceOfSatisfying(OrgException.class, e -> assertThat(e.getCode()).isEqualTo("REASON_REQUIRED"));
        assertThatThrownBy(() -> service.grant(ORG, "This reason is long enough", Set.of("resume-text"), "token", "123456"))
            .isInstanceOfSatisfying(OrgException.class, e -> assertThat(e.getCode()).isEqualTo("PROJECTION_INVALID"));
        verify(adminMfa, never()).verifyStepUp(anyString(), anyString(), anyString());
    }

    @Test
    void refusesWhenMfaIsMissing() {
        when(adminMfa.verifyStepUp(anyString(), anyString(), anyString())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.grant(ORG, "Investigate a customer-visible authentication failure", Set.of("org-summary"), "bad", "000000"))
            .isInstanceOfSatisfying(OrgException.class, e -> {
                assertThat(e.getStatus()).isEqualTo(401);
                assertThat(e.getCode()).isEqualTo("STEP_UP_REQUIRED");
            });
        verify(grants, never()).saveAndFlush(any());
    }

    @Test
    void notifiesTheOwnerOncePerRecipientWhenConfigured() {
        when(settings.getBool(anyString())).thenReturn(true);
        OrgMember owner = new OrgMember();
        owner.setUserId(101L);
        owner.setRole(OrgRole.OWNER);
        owner.setStatus(OrgMemberStatus.ACTIVE);
        when(members.findByOrgIdAndRoleInAndStatus(eq(ORG), any(), eq(OrgMemberStatus.ACTIVE))).thenReturn(List.of(owner, owner));
        User user = new User();
        user.setEmail("owner@acme.test");
        when(users.findById(101L)).thenReturn(Optional.of(user));

        service.grant(ORG, "Investigate a customer-visible authentication failure", Set.of("org-summary"), "token", "123456");

        verify(mail).sendEmail(eq("owner@acme.test"), eq("Kiwiply support accessed your workspace"), anyString(), eq(false), eq(true));
    }

    @Test
    void requiresAnActiveGrantAndAuditsEachAllowedProjection() {
        AdminBreakGlassGrant grant = new AdminBreakGlassGrant();
        grant.setId(91L);
        grant.setAdminLogin("support-admin");
        grant.setOrgId(ORG);
        grant.setReason("Investigate a customer-visible authentication failure");
        grant.setProjectionsJson("[\"org-summary\"]");
        grant.setCreatedAt(NOW);
        grant.setExpiresAt(NOW.plusSeconds(900));
        active.set(grant);

        assertThat(service.requireRead(ORG, "org-summary").getId()).isEqualTo(91L);
        verify(orgAudit).record(
            eq(ORG),
            eq("support-admin"),
            eq(null),
            eq(OrgAuditService.ADMIN_BREAK_GLASS_READ),
            eq(AdminAuditService.TARGET_BREAK_GLASS),
            eq(null),
            eq("91"),
            anyString(),
            eq(null),
            eq(null),
            eq(null),
            eq("HIGH")
        );
        assertThatThrownBy(() -> service.requireRead(ORG, "members"))
            .isInstanceOfSatisfying(OrgException.class, e -> assertThat(e.getCode()).isEqualTo("BREAK_GLASS_PROJECTION_DENIED"));
    }

    @Test
    void expiryAndRevokeRemoveTheReadBoundary() {
        AdminBreakGlassGrant grant = new AdminBreakGlassGrant();
        grant.setId(91L);
        grant.setAdminLogin("support-admin");
        grant.setOrgId(ORG);
        grant.setReason("Investigate a customer-visible authentication failure");
        grant.setProjectionsJson("[\"org-summary\"]");
        grant.setCreatedAt(NOW);
        grant.setExpiresAt(NOW.plusSeconds(900));
        active.set(grant);

        AdminBreakGlassService.GrantView revoked = service.revoke(ORG);
        assertThat(revoked.revokedAt()).isEqualTo(NOW);
        verify(adminAudit).record(eq(AdminAuditService.BREAK_GLASS_REVOKE), eq(AdminAuditService.TARGET_BREAK_GLASS), eq("91"), anyString(), anyString());

        assertThatThrownBy(() -> service.requireRead(ORG, "org-summary"))
            .isInstanceOfSatisfying(OrgException.class, e -> assertThat(e.getCode()).isEqualTo("BREAK_GLASS_REQUIRED"));

        grant.setRevokedAt(null);
        grant.setExpiresAt(NOW.minusSeconds(1));
        active.set(grant);
        assertThatThrownBy(() -> service.requireRead(ORG, "org-summary"))
            .isInstanceOfSatisfying(OrgException.class, e -> assertThat(e.getCode()).isEqualTo("BREAK_GLASS_REQUIRED"));
    }

    @Test
    void listsAndExportsOnlyGrantMetadataAndAuditsTheExport() {
        AdminBreakGlassGrant grant = new AdminBreakGlassGrant();
        grant.setId(91L);
        grant.setAdminLogin("support-admin");
        grant.setOrgId(ORG);
        grant.setReason("=Investigate a customer-visible authentication failure");
        grant.setProjectionsJson("[\"licenses-usage\"]");
        grant.setCreatedAt(NOW);
        grant.setExpiresAt(NOW.plusSeconds(900));
        Organization organization = organizations.findByOrgId(ORG).orElseThrow();
        when(organizations.findAllByOrgIdIn(any())).thenReturn(List.of(organization));
        when(grants.findLog(any(), any(), any(), any(), any(), any(), any(Pageable.class))).thenReturn(new PageImpl<>(List.of(grant)));

        var page = service.listLog("support-admin", ORG, "active", null, null, 0, 25);

        assertThat(page.getContent()).singleElement().satisfies(row -> {
            assertThat(row.organization()).isEqualTo("Acme Staffing");
            assertThat(row.projections()).containsExactly("licenses-usage");
            assertThat(row.status()).isEqualTo("ACTIVE");
            assertThat(row.reason()).startsWith("=");
        });

        String csv = service.exportLog("support-admin", ORG, "active", null, null);
        assertThat(csv).contains("grant_id,admin_login,organization_id,organization,reason,projections,created_at,expires_at,status,revoked_at");
        assertThat(csv).contains("'=Investigate a customer-visible authentication failure");
        verify(adminAudit).record(eq(AdminAuditService.EXPORT), eq(AdminAuditService.TARGET_BREAK_GLASS), eq("security-log"), eq(null), anyString());
    }
}
