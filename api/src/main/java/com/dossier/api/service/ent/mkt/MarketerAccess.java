package com.dossier.api.service.ent.mkt;

import com.dossier.api.domain.ent.talent.MarketerAssignment;
import com.dossier.api.domain.ent.talent.MarketerAssignmentVisibility;
import com.dossier.api.repository.ent.talent.MarketerAssignmentRepository;
import com.dossier.api.repository.ent.talent.MarketerAssignmentVisibilityRepository;
import com.dossier.api.service.org.OrgNotFoundException;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * The single O6 gate for "may this marketer see this part of this consultant".
 *
 * <p>Organization-scope callers retain their existing admin bypass. A narrower caller must have an ACTIVE assignment and the selected area must be
 * enabled on that assignment. Missing rows deliberately resolve to the documented standard set so an additive migration never makes existing work
 * disappear. Refusals use the generic 404 through {@link #require}.
 */
@Component
public class MarketerAccess {

    /** Internal names retained for existing callers; the wire/settings keys are exposed by {@link #key()}. */
    public enum Area {
        PROFILE("PROFILE_CONTACT"),
        RESUMES("RESUMES"),
        APPLICATIONS("APPLICATIONS"),
        INTERVIEWS("INTERVIEWS"),
        PLACEMENT("PLACEMENT_CLIENT"),
        SUBMISSIONS("SUBMISSIONS"),
        TIMESHEETS("TIMESHEETS"),
        DOCUMENTS("DOCUMENTS");

        private final String key;

        Area(String key) {
            this.key = key;
        }

        public String key() {
            return key;
        }

        public static Area fromKey(String key) {
            if (key == null) return null;
            for (Area area : values()) if (area.key.equals(key)) return area;
            return null;
        }
    }

    private final MarketerAssignmentRepository assignments;
    private final MarketerAssignmentVisibilityRepository visibility;
    private final MarketerVisibilitySettings settings;

    /** Test seam preserving the original O5 behavior for plain unit tests that do not need persistence. */
    public MarketerAccess() {
        this(null, null, null);
    }

    @Autowired
    public MarketerAccess(
        MarketerAssignmentRepository assignments,
        MarketerAssignmentVisibilityRepository visibility,
        MarketerVisibilitySettings settings
    ) {
        this.assignments = assignments;
        this.visibility = visibility;
        this.settings = settings;
    }

    /** True when the caller may see {@code area} of {@code consultantProfileId}. */
    public boolean allows(MktScope.View caller, Long consultantProfileId, Area area) {
        if (caller == null || consultantProfileId == null || area == null || !caller.sees(consultantProfileId)) return false;
        if (caller.all()) return true;
        if (assignments == null || visibility == null || settings == null) return true;

        MarketerAssignment assignment = assignments.findByOrgIdAndConsultantId(caller.orgId(), consultantProfileId).orElse(null);
        if (assignment == null || !"ACTIVE".equals(assignment.getStatus())) return false;
        if (!caller.memberId().equals(assignment.getMarketerMemberId()) && !caller.memberId().equals(assignment.getBackupMemberId())) return false;
        // The marketer must always be able to identify the assigned consultant and assignment.
        if (area == Area.PROFILE) return true;

        Map<String, Boolean> explicit = new HashMap<>();
        for (MarketerAssignmentVisibility row : visibility.findByOrgIdAndAssignmentId(caller.orgId(), assignment.getId())) explicit.put(row.getAreaKey(), row.isAllowed());
        return explicit.getOrDefault(area.key(), settings.defaultKeys(caller.orgId()).contains(area.key()));
    }

    /** The current effective area set for an assignment, used by the admin editor and the assignment-board summary. */
    public Set<Area> allowedAreas(Long orgId, MarketerAssignment assignment) {
        if (orgId == null || assignment == null || settings == null) return EnumSet.allOf(Area.class);
        Map<String, Boolean> explicit = new HashMap<>();
        if (visibility != null && assignment.getId() != null) {
            for (MarketerAssignmentVisibility row : visibility.findByOrgIdAndAssignmentId(orgId, assignment.getId())) explicit.put(row.getAreaKey(), row.isAllowed());
        }
        EnumSet<Area> out = EnumSet.noneOf(Area.class);
        for (Area area : Area.values()) if (area == Area.PROFILE || explicit.getOrDefault(area.key(), settings.defaultKeys(orgId).contains(area.key()))) out.add(area);
        return Set.copyOf(out);
    }

    /** The same question, answered as the generic 404 when the answer is no. */
    public void require(MktScope.View caller, Long consultantProfileId, Area area) {
        if (!allows(caller, consultantProfileId, area)) throw new OrgNotFoundException();
    }
}
