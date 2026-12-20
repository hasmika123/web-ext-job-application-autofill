package com.dossier.api.service.ent.mkt;

import com.dossier.api.domain.enumeration.PermissionScope;
import com.dossier.api.domain.ent.talent.MarketerAssignment;
import com.dossier.api.repository.ent.talent.MarketerAssignmentRepository;
import com.dossier.api.service.ent.OrgRoleService;
import com.dossier.api.service.ent.jobs.AssignmentScope;
import com.dossier.api.service.ent.TenantModule;
import com.dossier.api.service.ent.TenantModules;
import com.dossier.api.service.ent.authz.AuthorizationService;
import com.dossier.api.service.ent.authz.AuthzOperation;
import com.dossier.api.service.ent.authz.AuthzRequest;
import com.dossier.api.service.ent.authz.Beneficiary;
import com.dossier.api.service.org.OrgMembership;
import com.dossier.api.service.org.OrgNotFoundException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * The one gate every Marketing-workspace endpoint (`/api/orgs/{orgId}/mkt/**`) goes through. It answers two
 * questions: may this caller use the page at all, and WHICH consultants may it show them.
 *
 * <p>Gate (same generic 404 as an organization that does not exist, never a 403): the roles flag is on for the org, the marketing
 * module is on, and the caller holds the page's permission key (fixed authorization order of {@link AuthorizationService}).
 *
 * <p>Scope: a caller whose scope for the key is ORG sees every consultant; anyone narrower (ASSIGNED for a Marketing Specialist)
 * sees only the consultants that have a {@code marketer_assignment} row naming them as the marketer or the backup. The Marketing
 * workspace never widens beyond that, and a consultant id outside the set is answered as "not found" by {@link #require}.
 * E1: a marketer prepares, requests and records; the consultant submits. No endpoint behind this gate submits for anyone.
 */
@Service
public class MktScope {

    /** What the caller may see. {@code all} means every consultant of the org (then {@code consultantIds} is empty and unused). */
    public record View(Long orgId, Long memberId, boolean all, Set<Long> consultantIds, MarketerAccess access) implements AssignmentScope {
        public View(Long orgId, Long memberId, boolean all, Set<Long> consultantIds) {
            this(orgId, memberId, all, consultantIds, new MarketerAccess());
        }

        @Override
        public boolean sees(Long consultantId) {
            return all || consultantIds.contains(consultantId);
        }

        public boolean allows(Long consultantId, MarketerAccess.Area area) {
            return access == null ? sees(consultantId) : access.allows(this, consultantId, area);
        }

        /**
         * The assignment ids narrowed to one visibility area. Org-scope callers keep the repository convention of
         * passing an empty collection together with {@code all=true}.
         */
        public Set<Long> consultantIds(MarketerAccess.Area area) {
            if (all || area == null) return consultantIds;
            return consultantIds.stream().filter(id -> allows(id, area)).collect(java.util.stream.Collectors.toUnmodifiableSet());
        }
    }

    private final OrgRoleService roles;
    private final TenantModules modules;
    private final AuthorizationService authorization;
    private final MarketerAssignmentRepository assignments;
    private final MarketerAccess marketerAccess;

    public MktScope(OrgRoleService roles, TenantModules modules, AuthorizationService authorization, MarketerAssignmentRepository assignments) {
        this(roles, modules, authorization, assignments, new MarketerAccess());
    }

    @org.springframework.beans.factory.annotation.Autowired
    public MktScope(
        OrgRoleService roles,
        TenantModules modules,
        AuthorizationService authorization,
        MarketerAssignmentRepository assignments,
        MarketerAccess marketerAccess
    ) {
        this.roles = roles;
        this.modules = modules;
        this.authorization = authorization;
        this.assignments = assignments;
        this.marketerAccess = marketerAccess;
    }

    /** Gate on {@code permissionKey} and resolve the consultants the caller may see. Throws {@link OrgNotFoundException} (404) otherwise. */
    public View resolve(OrgMembership me, String permissionKey) {
        if (me == null || !roles.rolesFromData(me.orgId()) || !modules.isOn(TenantModule.MARKETING, me.orgId())) throw new OrgNotFoundException();
        authorization.require(AuthzRequest.of(me.orgId(), List.of(permissionKey), Beneficiary.NONE, null, AuthzOperation.READ).withActor(me));
        PermissionScope scope = me.scopeFor(permissionKey).orElseThrow(OrgNotFoundException::new);
        if (scope == PermissionScope.ORG) return new View(me.orgId(), me.memberId(), true, Set.of(), marketerAccess);
        Set<Long> ids = new HashSet<>();
        // A PAUSED (or otherwise not ACTIVE) assignment no longer gives its marketer or backup sight of the consultant.
        for (MarketerAssignment a : assignments.findByOrgIdAndMarketerMemberId(me.orgId(), me.memberId())) if (active(a)) ids.add(a.getConsultantId());
        for (MarketerAssignment a : assignments.findByOrgIdAndBackupMemberId(me.orgId(), me.memberId())) if (active(a)) ids.add(a.getConsultantId());
        return new View(me.orgId(), me.memberId(), false, Set.copyOf(ids), marketerAccess);
    }

    private static boolean active(MarketerAssignment a) {
        return "ACTIVE".equals(a.getStatus());
    }

    /** A consultant id the caller may not see is the same 404 as one that does not exist. */
    public void require(View view, Long consultantId) {
        if (!view.sees(consultantId)) throw new OrgNotFoundException();
    }

    /** Area-aware variant used by mkt services so hidden data is refused with the same generic 404. */
    public void require(View view, Long consultantId, MarketerAccess.Area area) {
        requireArea(view, consultantId, area);
    }

    /**
     * Direct area gate for service code. Keeping this as a static seam means existing unit tests that mock the page scope
     * still exercise the actual visibility decision carried by the resolved {@link View}.
     */
    public static void requireArea(View view, Long consultantId, MarketerAccess.Area area) {
        if (view == null || !view.allows(consultantId, area)) throw new OrgNotFoundException();
    }
}
