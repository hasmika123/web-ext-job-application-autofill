package com.dossier.api.service.ent;

import com.dossier.api.domain.ent.AdminBreakGlassGrant;
import com.dossier.api.domain.ent.OrgHostname;
import com.dossier.api.domain.ent.billing.OrgModuleLicense;
import com.dossier.api.domain.ent.billing.UsageCounter;
import com.dossier.api.domain.org.OrgMember;
import com.dossier.api.domain.org.OrgAuditEvent;
import com.dossier.api.domain.org.Organization;
import com.dossier.api.domain.User;
import com.dossier.api.domain.enumeration.OrgMemberStatus;
import com.dossier.api.domain.enumeration.OrgRole;
import com.dossier.api.repository.ent.AdminBreakGlassGrantRepository;
import com.dossier.api.repository.ent.OrgHostnameRepository;
import com.dossier.api.repository.ent.billing.OrgModuleLicenseRepository;
import com.dossier.api.repository.ent.billing.UsageCounterRepository;
import com.dossier.api.repository.org.OrgAuditEventRepository;
import com.dossier.api.repository.org.OrgMemberRepository;
import com.dossier.api.repository.org.OrganizationRepository;
import com.dossier.api.repository.UserRepository;
import com.dossier.api.security.SecurityUtils;
import com.dossier.api.service.AdminAuditService;
import com.dossier.api.service.AdminMfaService;
import com.dossier.api.service.MailService;
import com.dossier.api.service.dto.AdminOrgDTOs;
import com.dossier.api.service.org.OrgAuditService;
import com.dossier.api.service.org.OrgException;
import com.dossier.api.service.settings.EnterpriseSettingKeys;
import com.dossier.api.service.settings.SettingsService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Enforces the grant boundary for platform support access. Every projection read in this service
 * passes through {@link #requireRead} before returning data.
 */
@Service
@Transactional
public class AdminBreakGlassService {

    public static final int MIN_REASON_LENGTH = 20;
    public static final int MAX_LOG_PAGE_SIZE = 100;
    public static final int MAX_LOG_EXPORT_ROWS = 5000;

    public record GrantView(
        Long id,
        Long orgId,
        String adminLogin,
        String reason,
        Set<String> projections,
        Instant createdAt,
        Instant expiresAt,
        Instant revokedAt
    ) {}

    public record GrantLogView(
        Long id,
        Long orgId,
        String organization,
        String adminLogin,
        String reason,
        List<String> projections,
        Instant createdAt,
        Instant expiresAt,
        Instant revokedAt,
        String status
    ) {}

    public record ProjectionView(String projection, Instant grantExpiresAt, Object data) {}

    public record OrgSummaryView(
        Long id,
        String name,
        String displayName,
        String slug,
        String type,
        String status,
        String accountMode,
        String sizeBand,
        String country,
        String subdomain,
        boolean subdomainEnabled,
        int configVersion,
        Instant createdAt,
        long memberCount,
        long pendingInvites,
        String baseDomain,
        AdminOrgDTOs.Enterprise enterprise,
        List<AdminOrgDTOs.Module> modules
    ) {}

    public record MemberView(Long id, String label, String role, String status) {}

    public record LicenseView(
        Long id,
        String moduleKey,
        Long productId,
        Long priceId,
        String quantityBasis,
        String roleKey,
        Integer quantity,
        String status,
        Instant startsAt,
        Instant endsAt
    ) {}

    public record UsageView(Long id, Long consultantId, String featureKey, String periodKey, Long used, Long allowance, Instant updatedAt) {}

    public record AuditView(Long id, String actorLogin, String action, String targetType, String targetId, String details, String risk, Instant createdAt) {}

    private final AdminBreakGlassGrantRepository grants;
    private final OrganizationRepository organizations;
    private final AdminOrgService adminOrganizations;
    private final OrgMemberRepository members;
    private final OrgHostnameRepository hostnames;
    private final OrgModuleLicenseRepository licenses;
    private final UsageCounterRepository usageCounters;
    private final OrgAuditEventRepository orgAuditEvents;
    private final UserRepository users;
    private final MailService mail;
    private final AdminMfaService adminMfa;
    private final AdminAuditService adminAudit;
    private final OrgAuditService orgAudit;
    private final SettingsService settings;
    private final ObjectMapper mapper;
    private final String securityMailbox;
    private Clock clock = Clock.systemUTC();

    public AdminBreakGlassService(
        AdminBreakGlassGrantRepository grants,
        OrganizationRepository organizations,
        AdminOrgService adminOrganizations,
        OrgMemberRepository members,
        OrgHostnameRepository hostnames,
        OrgModuleLicenseRepository licenses,
        UsageCounterRepository usageCounters,
        OrgAuditEventRepository orgAuditEvents,
        UserRepository users,
        MailService mail,
        AdminMfaService adminMfa,
        AdminAuditService adminAudit,
        OrgAuditService orgAudit,
        SettingsService settings,
        ObjectMapper mapper,
        @Value("${dossier.admin.email:}") String securityMailbox
    ) {
        this.grants = grants;
        this.organizations = organizations;
        this.adminOrganizations = adminOrganizations;
        this.members = members;
        this.hostnames = hostnames;
        this.licenses = licenses;
        this.usageCounters = usageCounters;
        this.orgAuditEvents = orgAuditEvents;
        this.users = users;
        this.mail = mail;
        this.adminMfa = adminMfa;
        this.adminAudit = adminAudit;
        this.orgAudit = orgAudit;
        this.settings = settings;
        this.mapper = mapper;
        this.securityMailbox = securityMailbox;
    }

    /** Test seam; production uses UTC. */
    void setClock(Clock clock) {
        this.clock = clock;
    }

    public AdminMfaService.Challenge startChallenge(Long orgId) {
        requireOrganization(orgId);
        String login = currentLogin();
        return adminMfa
            .startStepUpChallenge(login, SecurityUtils.getCurrentUserId().orElse(null))
            .orElseThrow(() -> OrgException.coded(401, "STEP_UP_REQUIRED", "A fresh admin MFA code is required for support access.", java.util.Map.of()));
    }

    public GrantView grant(Long orgId, String rawReason, Collection<String> rawProjections, String mfaToken, String mfaCode) {
        Organization organization = requireOrganization(orgId);
        String login = currentLogin();
        String reason = requireReason(rawReason);
        Set<AdminBreakGlassProjection> projections = parseProjections(rawProjections);
        Instant now = clock.instant();

        if (grants.findActive(login, orgId, now).isPresent()) {
            throw OrgException.coded(409, "BREAK_GLASS_ALREADY_ACTIVE", "An active support grant already exists for this organization.", java.util.Map.of());
        }
        if (adminMfa.verifyStepUp(login, mfaToken, mfaCode).isEmpty()) {
            throw OrgException.coded(401, "STEP_UP_REQUIRED", "A fresh admin MFA code is required for support access.", java.util.Map.of());
        }

        int minutes = settings.getInt(EnterpriseSettingKeys.BREAKGLASS_MINUTES);
        AdminBreakGlassGrant grant = new AdminBreakGlassGrant();
        grant.setAdminLogin(login);
        grant.setOrgId(orgId);
        grant.setReason(reason);
        grant.setProjectionsJson(writeProjections(projections));
        grant.setCreatedAt(now);
        grant.setExpiresAt(now.plusSeconds(minutes * 60L));
        AdminBreakGlassGrant saved = grants.saveAndFlush(grant);

        String details = "grantId=" + saved.getId() + " projections=" + projections.stream().map(AdminBreakGlassProjection::wireValue).sorted().collect(Collectors.joining(",")) + " expiresAt=" + saved.getExpiresAt();
        adminAudit.record(AdminAuditService.BREAK_GLASS_GRANT, AdminAuditService.TARGET_BREAK_GLASS, String.valueOf(saved.getId()), reason, details);
        orgAudit.record(
            orgId,
            login,
            null,
            OrgAuditService.ADMIN_BREAK_GLASS_GRANT,
            AdminAuditService.TARGET_BREAK_GLASS,
            null,
            String.valueOf(saved.getId()),
            details + " reason=" + reason,
            null,
            null,
            null,
            "HIGH"
        );
        notifyGrant(organization, saved);
        return view(saved, projections);
    }

    @Transactional(readOnly = true)
    public GrantView active(Long orgId) {
        String login = currentLogin();
        AdminBreakGlassGrant grant = grants.findActive(login, orgId, clock.instant()).orElseThrow(() -> OrgException.coded(404, "BREAK_GLASS_NOT_FOUND", "There is no active support grant.", java.util.Map.of()));
        return view(grant, readProjections(grant));
    }

    /** The platform Security page's live, filterable grant log. It never returns tenant data. */
    @Transactional(readOnly = true)
    public org.springframework.data.domain.Page<GrantLogView> listLog(
        String rawAdminLogin,
        Long orgId,
        String rawStatus,
        Instant from,
        Instant to,
        Integer page,
        Integer size
    ) {
        int pageNumber = page == null ? 0 : page;
        int pageSize = size == null ? 25 : size;
        if (pageNumber < 0) throw OrgException.coded(400, "VALIDATION", "page: from 0", Map.of("field", "page"));
        if (pageSize < 1 || pageSize > MAX_LOG_PAGE_SIZE) throw OrgException.coded(400, "VALIDATION", "size: 1 to " + MAX_LOG_PAGE_SIZE, Map.of("field", "size"));
        if (from != null && to != null && !from.isBefore(to)) throw OrgException.coded(400, "VALIDATION", "from: must be before to", Map.of("field", "from"));
        String adminLogin = blankToNull(rawAdminLogin);
        String status = normalizeStatus(rawStatus);
        var rows = grants.findLog(adminLogin, orgId, status, from, to, clock.instant(), PageRequest.of(pageNumber, pageSize));
        return toLogPage(rows);
    }

    /** Create the audited CSV described by X6.17. The export contains grant metadata only. */
    public String exportLog(
        String rawAdminLogin,
        Long orgId,
        String rawStatus,
        Instant from,
        Instant to
    ) {
        if (from != null && to != null && !from.isBefore(to)) throw OrgException.coded(400, "VALIDATION", "from: must be before to", Map.of("field", "from"));
        String adminLogin = blankToNull(rawAdminLogin);
        String status = normalizeStatus(rawStatus);
        Instant now = clock.instant();
        var page = grants.findLog(adminLogin, orgId, status, from, to, now, PageRequest.of(0, MAX_LOG_EXPORT_ROWS));
        var rows = toLogPage(page).getContent();
        StringBuilder csv = new StringBuilder();
        csv.append(com.dossier.api.service.ent.export.CsvSafe.row("grant_id", "admin_login", "organization_id", "organization", "reason", "projections", "created_at", "expires_at", "status", "revoked_at"));
        for (GrantLogView row : rows) {
            csv.append(
                com.dossier.api.service.ent.export.CsvSafe.row(
                    row.id(),
                    row.adminLogin(),
                    row.orgId(),
                    row.organization(),
                    row.reason(),
                    String.join(", ", row.projections()),
                    row.createdAt(),
                    row.expiresAt(),
                    row.status(),
                    row.revokedAt()
                )
            );
        }
        adminAudit.record(
            AdminAuditService.EXPORT,
            AdminAuditService.TARGET_BREAK_GLASS,
            "security-log",
            null,
            "rows=" + rows.size() + " filters=" + exportFilterDetails(adminLogin, orgId, status, from, to)
        );
        return csv.toString();
    }

    public GrantView revoke(Long orgId) {
        String login = currentLogin();
        AdminBreakGlassGrant grant = grants.findActive(login, orgId, clock.instant()).orElseThrow(() -> OrgException.coded(404, "BREAK_GLASS_NOT_FOUND", "There is no active support grant.", java.util.Map.of()));
        grant.setRevokedAt(clock.instant());
        AdminBreakGlassGrant saved = grants.saveAndFlush(grant);
        String details = "grantId=" + saved.getId() + " revokedAt=" + saved.getRevokedAt();
        adminAudit.record(AdminAuditService.BREAK_GLASS_REVOKE, AdminAuditService.TARGET_BREAK_GLASS, String.valueOf(saved.getId()), saved.getReason(), details);
        orgAudit.record(
            orgId,
            login,
            null,
            OrgAuditService.ADMIN_BREAK_GLASS_REVOKE,
            AdminAuditService.TARGET_BREAK_GLASS,
            null,
            String.valueOf(saved.getId()),
            details,
            null,
            null,
            null,
            "HIGH"
        );
        return view(saved, readProjections(saved));
    }

    /** Require both an active grant and the exact projection requested by a future read endpoint. */
    public AdminBreakGlassGrant requireRead(Long orgId, String rawProjection) {
        AdminBreakGlassProjection projection = parseProjection(rawProjection);
        String login = currentLogin();
        AdminBreakGlassGrant grant = grants.findActive(login, orgId, clock.instant()).orElseThrow(() -> OrgException.coded(403, "BREAK_GLASS_REQUIRED", "An active support grant is required.", java.util.Map.of()));
        if (!readProjections(grant).contains(projection)) {
            throw OrgException.coded(403, "BREAK_GLASS_PROJECTION_DENIED", "That projection was not included in the support grant.", java.util.Map.of("projection", projection.wireValue()));
        }
        orgAudit.record(
            orgId,
            login,
            null,
            OrgAuditService.ADMIN_BREAK_GLASS_READ,
            AdminAuditService.TARGET_BREAK_GLASS,
            null,
            String.valueOf(grant.getId()),
            "projection=" + projection.wireValue() + " grantId=" + grant.getId() + " reason=" + grant.getReason(),
            null,
            null,
            null,
            "HIGH"
        );
        return grant;
    }

    /** Read one of the documented support projections, only after {@link #requireRead} succeeds. */
    public ProjectionView read(Long orgId, String rawProjection) {
        AdminBreakGlassGrant grant = requireRead(orgId, rawProjection);
        AdminBreakGlassProjection projection = parseProjection(rawProjection);
        Object data = switch (projection) {
            case ORG_SUMMARY -> summaryView(adminOrganizations.detail(orgId));
            case MEMBERS -> members.findByOrgIdOrderByIdAsc(orgId).stream().map(AdminBreakGlassService::memberView).toList();
            case LICENSES_USAGE -> new LicenseUsageView(
                licenses.findByOrgIdOrderByModuleKeyAscStartsAtDesc(orgId).stream().map(AdminBreakGlassService::licenseView).toList(),
                usageCounters.findByOrgId(orgId).stream().map(AdminBreakGlassService::usageView).toList()
            );
            case HOSTNAMES -> hostnames.findByOrgIdOrderByCreatedAt(orgId).stream().map(AdminBreakGlassService::hostnameView).toList();
            case AUDIT_TAIL -> orgAuditEvents
                .findByOrgId(orgId, PageRequest.of(0, 50, Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id"))))
                .getContent()
                .stream()
                .map(AdminBreakGlassService::auditView)
                .toList();
        };
        return new ProjectionView(projection.wireValue(), grant.getExpiresAt(), data);
    }

    public record LicenseUsageView(List<LicenseView> licenses, List<UsageView> usageCounters) {}

    private Organization requireOrganization(Long orgId) {
        if (orgId == null) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND);
        return organizations.findByOrgId(orgId).orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND));
    }

    private void notifyGrant(Organization organization, AdminBreakGlassGrant grant) {
        String subject = "Kiwiply support accessed your workspace";
        String body =
            "<p>Kiwiply support opened a short-lived, read-only support grant for <strong>" + organization.getName() + "</strong>.</p>" +
            "<p>The grant expires at " + grant.getExpiresAt() + ". The access reason was recorded in your organization's audit trail.</p>";
        if (settings.getBool(EnterpriseSettingKeys.BREAKGLASS_NOTIFY_OWNER)) {
            java.util.Set<String> recipients = new java.util.LinkedHashSet<>();
            for (OrgMember member : members.findByOrgIdAndRoleInAndStatus(organization.getId(), java.util.Set.of(OrgRole.OWNER), OrgMemberStatus.ACTIVE)) {
                if (member.getUserId() == null) continue;
                users.findById(member.getUserId()).map(User::getEmail).filter(email -> email != null && !email.isBlank()).ifPresent(recipients::add);
            }
            for (String recipient : recipients) mail.sendEmail(recipient, subject, body, false, true);
        }
        if (securityMailbox != null && !securityMailbox.isBlank()) {
            String securityBody =
                "Support grant " + grant.getId() + " opened by " + grant.getAdminLogin() + " for organization " + organization.getId() +
                " (" + organization.getName() + ") until " + grant.getExpiresAt() + ". Reason: " + grant.getReason();
            mail.sendEmail(securityMailbox, "Kiwiply break-glass support access", securityBody, false, false);
        }
    }

    private static String currentLogin() {
        return SecurityUtils.getCurrentUserLogin().filter(login -> !login.isBlank()).orElseThrow(() -> OrgException.coded(401, "UNAUTHENTICATED", "An authenticated platform admin is required.", java.util.Map.of()));
    }

    private org.springframework.data.domain.Page<GrantLogView> toLogPage(org.springframework.data.domain.Page<AdminBreakGlassGrant> page) {
        Set<Long> orgIds = page.getContent().stream().map(AdminBreakGlassGrant::getOrgId).collect(Collectors.toSet());
        Map<Long, String> names = new HashMap<>();
        if (!orgIds.isEmpty()) {
            for (Organization organization : organizations.findAllByOrgIdIn(orgIds)) {
                String label = organization.getDisplayName();
                if (label == null || label.isBlank()) label = organization.getName();
                if (label == null || label.isBlank()) label = "Organization " + organization.getId();
                names.put(organization.getId(), label);
            }
        }
        Instant now = clock.instant();
        return page.map(grant -> new GrantLogView(
            grant.getId(),
            grant.getOrgId(),
            names.getOrDefault(grant.getOrgId(), "Organization " + grant.getOrgId()),
            grant.getAdminLogin(),
            grant.getReason(),
            readProjections(grant).stream().map(AdminBreakGlassProjection::wireValue).sorted().toList(),
            grant.getCreatedAt(),
            grant.getExpiresAt(),
            grant.getRevokedAt(),
            grant.getRevokedAt() != null ? "REVOKED" : grant.getExpiresAt().isAfter(now) ? "ACTIVE" : "EXPIRED"
        ));
    }

    private static String blankToNull(String value) {
        String normalized = value == null ? "" : value.strip();
        return normalized.isEmpty() ? null : normalized;
    }

    private static String normalizeStatus(String rawStatus) {
        String status = blankToNull(rawStatus);
        if (status == null) return null;
        status = status.toUpperCase(Locale.ROOT);
        if (!Set.of("ACTIVE", "EXPIRED", "REVOKED").contains(status)) {
            throw OrgException.coded(400, "VALIDATION", "status: ACTIVE, EXPIRED or REVOKED", Map.of("field", "status"));
        }
        return status;
    }

    private static String exportFilterDetails(String adminLogin, Long orgId, String status, Instant from, Instant to) {
        return "adminLogin=" + String.valueOf(adminLogin) + ",orgId=" + String.valueOf(orgId) + ",status=" + String.valueOf(status) + ",from=" + String.valueOf(from) + ",to=" + String.valueOf(to);
    }

    private static String requireReason(String rawReason) {
        String reason = rawReason == null ? "" : rawReason.strip();
        if (reason.length() < MIN_REASON_LENGTH) throw OrgException.coded(422, "REASON_REQUIRED", "reason: at least " + MIN_REASON_LENGTH + " characters are required", java.util.Map.of("field", "reason", "minLength", MIN_REASON_LENGTH));
        return reason.length() > 500 ? reason.substring(0, 500) : reason;
    }

    private static Set<AdminBreakGlassProjection> parseProjections(Collection<String> rawProjections) {
        if (rawProjections == null || rawProjections.isEmpty()) throw OrgException.coded(422, "PROJECTIONS_REQUIRED", "At least one allow-listed projection is required.", java.util.Map.of("field", "projections"));
        EnumSet<AdminBreakGlassProjection> out = EnumSet.noneOf(AdminBreakGlassProjection.class);
        for (String raw : rawProjections) {
            try {
                out.add(AdminBreakGlassProjection.parse(raw));
            } catch (IllegalArgumentException e) {
                throw OrgException.coded(422, "PROJECTION_INVALID", "Only documented support projections may be requested.", java.util.Map.of("field", "projections"));
            }
        }
        return Set.copyOf(out);
    }

    private static AdminBreakGlassProjection parseProjection(String rawProjection) {
        try {
            return AdminBreakGlassProjection.parse(rawProjection);
        } catch (IllegalArgumentException e) {
            throw OrgException.coded(422, "PROJECTION_INVALID", "Only documented support projections may be requested.", java.util.Map.of("field", "projection"));
        }
    }

    private String writeProjections(Set<AdminBreakGlassProjection> projections) {
        try {
            return mapper.writeValueAsString(projections.stream().map(AdminBreakGlassProjection::wireValue).sorted().toList());
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialize support projections", e);
        }
    }

    private Set<AdminBreakGlassProjection> readProjections(AdminBreakGlassGrant grant) {
        try {
            List<String> values = mapper.readValue(grant.getProjectionsJson(), mapper.getTypeFactory().constructCollectionType(List.class, String.class));
            EnumSet<AdminBreakGlassProjection> out = EnumSet.noneOf(AdminBreakGlassProjection.class);
            for (String value : values) out.add(AdminBreakGlassProjection.parse(value));
            return Set.copyOf(out);
        } catch (Exception e) {
            throw new IllegalStateException("Invalid stored support projections for grant " + grant.getId(), e);
        }
    }

    private static GrantView view(AdminBreakGlassGrant grant, Set<AdminBreakGlassProjection> projections) {
        return new GrantView(
            grant.getId(),
            grant.getOrgId(),
            grant.getAdminLogin(),
            grant.getReason(),
            projections.stream().map(AdminBreakGlassProjection::wireValue).collect(Collectors.toUnmodifiableSet()),
            grant.getCreatedAt(),
            grant.getExpiresAt(),
            grant.getRevokedAt()
        );
    }

    private static MemberView memberView(OrgMember member) {
        String label = member.getDisplayLabel();
        if (label == null || label.isBlank()) label = member.getInviteName();
        if (label == null || label.isBlank()) label = "Member";
        return new MemberView(member.getId(), label, member.getRole() == null ? null : member.getRole().name(), member.getStatus() == null ? null : member.getStatus().name());
    }

    private static OrgSummaryView summaryView(AdminOrgDTOs.Detail detail) {
        return new OrgSummaryView(
            detail.id(),
            detail.name(),
            detail.displayName(),
            detail.slug(),
            detail.type(),
            detail.status(),
            detail.accountMode(),
            detail.sizeBand(),
            detail.country(),
            detail.subdomain(),
            detail.subdomainEnabled(),
            detail.configVersion(),
            detail.createdAt(),
            detail.memberCount(),
            detail.pendingInvites(),
            detail.baseDomain(),
            detail.enterprise(),
            detail.modules()
        );
    }

    private static LicenseView licenseView(OrgModuleLicense license) {
        return new LicenseView(
            license.getId(),
            license.getModuleKey(),
            license.getProductId(),
            license.getPriceId(),
            license.getQuantityBasis(),
            license.getRoleKey(),
            license.getQuantity(),
            license.getStatus(),
            license.getStartsAt(),
            license.getEndsAt()
        );
    }

    private static UsageView usageView(UsageCounter counter) {
        return new UsageView(counter.getId(), counter.getConsultantId(), counter.getFeatureKey(), counter.getPeriodKey(), counter.getUsed(), counter.getAllowance(), counter.getUpdatedAt());
    }

    private static AdminOrgDTOs.Hostname hostnameView(OrgHostname hostname) {
        return new AdminOrgDTOs.Hostname(
            hostname.getId(),
            hostname.getHostname(),
            hostname.getKind() == null ? null : hostname.getKind().name(),
            hostname.getStatus() == null ? null : hostname.getStatus().name(),
            hostname.isPrimary(),
            hostname.getCertState() == null ? null : hostname.getCertState().name(),
            hostname.getActivatedAt(),
            hostname.getSuspendedAt(),
            hostname.getCreatedAt()
        );
    }

    private static AuditView auditView(OrgAuditEvent event) {
        return new AuditView(event.getId(), event.getActorLogin(), event.getAction(), event.getTargetType(), event.getTargetId(), event.getDetails(), event.getRisk(), event.getCreatedAt());
    }
}
