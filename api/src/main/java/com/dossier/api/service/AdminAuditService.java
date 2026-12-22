package com.dossier.api.service;

import com.dossier.api.domain.AdminAuditEvent;
import com.dossier.api.repository.AdminAuditEventRepository;
import com.dossier.api.security.SecurityUtils;
import com.dossier.api.service.dto.AdminAuditEventDTO;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Writes and reads the admin audit trail (Phase 9.A1).
 *
 * {@code record(...)} runs in the CALLER's transaction (no REQUIRES_NEW): the audit row and the
 * action it describes commit or roll back together, so we never log an action that didn't happen
 * (or miss logging one that did). The actor is taken from the security context.
 *
 * Common {@code action} keys live here as constants so callers don't typo them. The list grows
 * with each admin feature (A1.4 user actions, A2 sessions, …).
 */
@Service
public class AdminAuditService {

    // --- Action keys (extend as admin features land) ---
    public static final String TARGET_USER = "USER";

    public static final String USER_ACTIVATE = "USER_ACTIVATE";
    public static final String USER_DEACTIVATE = "USER_DEACTIVATE";
    public static final String USER_UPDATE = "USER_UPDATE";
    public static final String USER_DELETE = "USER_DELETE";
    public static final String USER_RESET_PASSWORD = "USER_RESET_PASSWORD";
    public static final String USER_GRANT_ADMIN = "USER_GRANT_ADMIN";
    public static final String USER_REVOKE_ADMIN = "USER_REVOKE_ADMIN";
    public static final String USER_FORCE_LOGOUT = "USER_FORCE_LOGOUT";
    public static final String USER_PII_VIEW = "USER_PII_VIEW";
    public static final String AI_QUOTA_SET = "AI_QUOTA_SET";
    public static final String AI_QUOTA_CLEAR = "AI_QUOTA_CLEAR";
    public static final String TARGET_BUG_REPORT = "BUG_REPORT";
    public static final String BUG_TRIAGE_UPDATE = "BUG_TRIAGE_UPDATE";
    public static final String CUSTOMER_NOTE_ADD = "CUSTOMER_NOTE_ADD";
    public static final String TARGET_SALES_INQUIRY = "SALES_INQUIRY";
    public static final String INQUIRY_UPDATE = "INQUIRY_UPDATE";
    public static final String SESSION_REVOKE = "SESSION_REVOKE";
    public static final String EXPORT = "EXPORT";
    public static final String TARGET_BREAK_GLASS = "BREAK_GLASS";
    public static final String BREAK_GLASS_GRANT = "BREAK_GLASS_GRANT";
    public static final String BREAK_GLASS_REVOKE = "BREAK_GLASS_REVOKE";
    public static final String BREAK_GLASS_READ = "BREAK_GLASS_READ";
    public static final String TARGET_JOB_SOURCE = "JOB_SOURCE";
    public static final String JOB_SOURCE_ADD = "JOB_SOURCE_ADD";
    public static final String JOB_SOURCE_TOGGLE = "JOB_SOURCE_TOGGLE";
    public static final String JOB_SOURCE_CLASSIFY = "JOB_SOURCE_CLASSIFY";
    public static final String TARGET_DEMO = "DEMO";
    /** Legacy: written while the demo switch lived in the database. Kept so old audit rows still render. */
    public static final String DEMO_ENABLE = "DEMO_ENABLE";
    public static final String DEMO_DISABLE = "DEMO_DISABLE";
    public static final String DEMO_RESET = "DEMO_RESET";

    // Admin AI config (I1.9 / I1.11): one row per runtime AI setting write, one per provider test.
    public static final String TARGET_AI_SETTING = "AI_SETTING";
    public static final String AI_CONFIG_CHANGE = "AI_CONFIG_CHANGE";
    // Generic runtime settings (A5.1): one row per setting write through /api/admin/settings (set, reset or revert).
    // The AI page keeps AI_CONFIG_CHANGE; both write the same app_setting rows.
    public static final String TARGET_SETTING = "SETTING";
    public static final String SETTING_CHANGE = "SETTING_CHANGE";
    // Platform admin: organizations and hostnames (X1.11). The tenant's own trail gets a matching ADMIN_* row.
    public static final String TARGET_ORG = "ORG";
    public static final String ORG_CREATE = "ORG_CREATE";
    public static final String ORG_SUBDOMAIN_PROVISION = "ORG_SUBDOMAIN_PROVISION";
    public static final String ORG_OWNER_PASSWORD_RESET = "ORG_OWNER_PASSWORD_RESET";
    public static final String ORG_ENTERPRISE_SET = "ORG_ENTERPRISE_SET";
    public static final String ORG_MODULE_SET = "ORG_MODULE_SET";
    public static final String ORG_BILLING_START = "ORG_BILLING_START";
    /** ORG-BILLING-BUILD.md step 3b: the platform admin suspends an organization (by hand, never automatic) or resumes it. */
    public static final String ORG_SUSPEND = "ORG_SUSPEND";
    public static final String ORG_RESUME = "ORG_RESUME";
    /** CUSTOM-DOMAINS-BUILD.md (A4b): the platform admin re-ran an address's DNS check and certificate probe. */
    public static final String DOMAIN_RECHECK = "DOMAIN_RECHECK";
    /** X3.7: a platform admin registered or withdrew a hostname as a Google GIS origin. */
    public static final String DOMAIN_GOOGLE_ORIGIN = "DOMAIN_GOOGLE_ORIGIN";
    public static final String ORG_HOSTNAME_SUSPEND = "ORG_HOSTNAME_SUSPEND";
    public static final String ORG_HOSTNAME_RESUME = "ORG_HOSTNAME_RESUME";
    /** Decision O4, S10: seats of a SHARED organization moved from personal accounts to new enterprise accounts. */
    public static final String ORG_ACCOUNT_MIGRATE = "ORG_ACCOUNT_MIGRATE";
    public static final String TARGET_AI_PROVIDER = "AI_PROVIDER";
    public static final String AI_PROVIDER_TEST = "AI_PROVIDER_TEST";
    // Subscription module catalog writes (docs/subscriptions, K1.x). HIGH actions carry "risk=HIGH" in the details and a reason.
    public static final String TARGET_CATALOG = "CATALOG";
    public static final String CATALOG_SERVICE_CREATE = "CATALOG_SERVICE_CREATE";
    public static final String CATALOG_SERVICE_UPDATE = "CATALOG_SERVICE_UPDATE";
    public static final String CATALOG_SERVICE_RETIRE = "CATALOG_SERVICE_RETIRE";
    public static final String CATALOG_DEPENDENCIES_SET = "CATALOG_DEPENDENCIES_SET";
    public static final String CATALOG_PRICE_CREATE = "CATALOG_PRICE_CREATE";
    public static final String CATALOG_PRICE_PUBLISH = "CATALOG_PRICE_PUBLISH";
    public static final String CATALOG_PRICE_RETIRE = "CATALOG_PRICE_RETIRE";
    // Billing operations (K8.5): replaying a Stripe event and resolving a reconciler drift row are HIGH and carry a reason.
    public static final String TARGET_BILLING = "BILLING";
    public static final String BILLING_EVENT_REPLAY = "BILLING_EVENT_REPLAY";
    public static final String BILLING_DRIFT_RESOLVE = "BILLING_DRIFT_RESOLVE";

    private static final Logger LOG = LoggerFactory.getLogger(AdminAuditService.class);

    private final AdminAuditEventRepository repository;

    public AdminAuditService(AdminAuditEventRepository repository) {
        this.repository = repository;
    }

    /** Record an admin action. {@code reason} is required for PII access; pass null otherwise. */
    @Transactional
    public AdminAuditEvent record(String action, String targetType, String targetId, String reason, String details) {
        AdminAuditEvent event = new AdminAuditEvent();
        event.setActorLogin(SecurityUtils.getCurrentUserLogin().orElse("system"));
        event.setAction(action);
        event.setTargetType(targetType);
        event.setTargetId(targetId);
        event.setReason(reason);
        event.setDetails(details);
        event.setCreatedDate(Instant.now());
        AdminAuditEvent saved = repository.save(event);
        LOG.info("ADMIN AUDIT actor='{}' action='{}' target='{}:{}'", saved.getActorLogin(), action, targetType, targetId);
        return saved;
    }

    /** Convenience overload for a targeted action with no reason/details. */
    @Transactional
    public AdminAuditEvent record(String action, String targetType, String targetId) {
        return record(action, targetType, targetId, null, null);
    }

    /** Paginated read of the trail (newest first via the Pageable sort), optionally filtered by actor. */
    @Transactional(readOnly = true)
    public Page<AdminAuditEventDTO> findAll(String actorLogin, Pageable pageable) {
        Page<AdminAuditEvent> page = (actorLogin == null || actorLogin.isBlank())
            ? repository.findAll(pageable)
            : repository.findAllByActorLoginContainingIgnoreCase(actorLogin.trim(), pageable);
        return page.map(AdminAuditEventDTO::new);
    }
}
