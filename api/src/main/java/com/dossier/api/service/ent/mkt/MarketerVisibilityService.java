package com.dossier.api.service.ent.mkt;

import com.dossier.api.domain.ent.consultantws.CwsNotification;
import com.dossier.api.domain.ent.talent.MarketerAssignment;
import com.dossier.api.domain.ent.talent.MarketerAssignmentVisibility;
import com.dossier.api.domain.org.OrgMember;
import com.dossier.api.repository.ent.talent.MarketerAssignmentRepository;
import com.dossier.api.repository.ent.talent.MarketerAssignmentVisibilityRepository;
import com.dossier.api.repository.org.OrgMemberRepository;
import com.dossier.api.service.dto.ent.MarketingAssignmentsDTO;
import com.dossier.api.service.dto.ent.MarketingAssignmentsDTO.Visibility;
import com.dossier.api.service.dto.ent.MarketingAssignmentsDTO.VisibilityArea;
import com.dossier.api.service.dto.ent.MarketingAssignmentsDTO.VisibilityRequest;
import com.dossier.api.service.ent.consultantws.ConsultantNotificationGenerator;
import com.dossier.api.service.ent.marketing.MarketingAssignmentsService;
import com.dossier.api.service.ent.members.MemberAccess;
import com.dossier.api.service.org.OrgAuditService;
import com.dossier.api.service.org.OrgMembership;
import com.dossier.api.service.org.OrgNotFoundException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read/write contract for O6 visibility choices on the Marketing Assignments board. */
@Service
public class MarketerVisibilityService {

    public static final String AUDIT_VISIBILITY_UPDATE = "MARKETING_VISIBILITY_UPDATE";

    private static final Logger LOG = LoggerFactory.getLogger(MarketerVisibilityService.class);

    private final MarketerAssignmentRepository assignments;
    private final MarketerAssignmentVisibilityRepository visibility;
    private final MarketerVisibilitySettings settings;
    private final MarketerAccess marketerAccess;
    private final MemberAccess members;
    private final OrgAuditService audit;
    private final OrgMemberRepository memberRows;
    private final ConsultantNotificationGenerator consultantFeed;
    private final Clock clock;

    @Autowired
    public MarketerVisibilityService(
        MarketerAssignmentRepository assignments,
        MarketerAssignmentVisibilityRepository visibility,
        MarketerVisibilitySettings settings,
        MarketerAccess marketerAccess,
        MemberAccess members,
        OrgAuditService audit,
        OrgMemberRepository memberRows,
        ConsultantNotificationGenerator consultantFeed
    ) {
        this(assignments, visibility, settings, marketerAccess, members, audit, memberRows, consultantFeed, Clock.systemUTC());
    }

    MarketerVisibilityService(
        MarketerAssignmentRepository assignments,
        MarketerAssignmentVisibilityRepository visibility,
        MarketerVisibilitySettings settings,
        MarketerAccess marketerAccess,
        MemberAccess members,
        OrgAuditService audit,
        OrgMemberRepository memberRows,
        ConsultantNotificationGenerator consultantFeed,
        Clock clock
    ) {
        this.assignments = assignments;
        this.visibility = visibility;
        this.settings = settings;
        this.marketerAccess = marketerAccess;
        this.members = members;
        this.audit = audit;
        this.memberRows = memberRows;
        this.consultantFeed = consultantFeed;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Visibility get(OrgMembership me, Long consultantId) {
        MarketerAssignment assignment = managedAssignment(me, consultantId);
        return dto(assignment);
    }

    @Transactional
    public Visibility update(OrgMembership me, Long consultantId, VisibilityRequest request) {
        MarketerAssignment assignment = managedAssignment(me, consultantId);
        if (request == null || request.allowedAreas() == null) throw com.dossier.api.service.org.OrgException.invalid("allowedAreas", "is required");

        Set<String> submitted = new HashSet<>(request.allowedAreas());
        if (submitted.size() != request.allowedAreas().size()) throw com.dossier.api.service.org.OrgException.invalid("allowedAreas", "must not contain duplicates");
        for (String key : submitted) if (settings.definition(key) == null) throw com.dossier.api.service.org.OrgException.invalid("allowedAreas", "contains an unknown area");
        submitted.add("PROFILE_CONTACT");

        Set<String> before = keys(marketerAccess.allowedAreas(me.orgId(), assignment));
        Instant now = Instant.now(clock);
        Map<String, MarketerAssignmentVisibility> rows = new HashMap<>();
        for (MarketerAssignmentVisibility row : visibility.findByOrgIdAndAssignmentId(me.orgId(), assignment.getId())) rows.put(row.getAreaKey(), row);
        List<MarketerAssignmentVisibility> save = new ArrayList<>();
        for (MarketerVisibilitySettings.Definition definition : settings.areas()) {
            MarketerAssignmentVisibility row = rows.get(definition.key());
            if (row == null) {
                row = new MarketerAssignmentVisibility();
                row.setOrgId(me.orgId());
                row.setAssignmentId(assignment.getId());
                row.setAreaKey(definition.key());
                row.setCreatedAt(now);
            }
            row.setAllowed(submitted.contains(definition.key()));
            row.setUpdatedAt(now);
            row.setUpdatedByMemberId(me.memberId());
            save.add(row);
        }
        visibility.saveAll(save);

        Set<String> after = Set.copyOf(submitted);
        String details = "consultant=" + consultantId + " marketer=" + assignment.getMarketerMemberId() + " before=" + before + " after=" + after;
        audit.record(me.orgId(), me.login(), me.role(), AUDIT_VISIBILITY_UPDATE, OrgAuditService.TARGET_CONSULTANT, null, String.valueOf(consultantId), details, null, null, null, "HIGH");
        notifyConsultant(me.orgId(), assignment, before, after, now);
        return dto(assignment);
    }

    private MarketerAssignment managedAssignment(OrgMembership me, Long consultantId) {
        if (me == null || consultantId == null || consultantId <= 0) throw new OrgNotFoundException();
        members.requireWritable(me, MarketingAssignmentsService.KEY_MANAGE);
        members.requireScope(me, MarketingAssignmentsService.KEY_MANAGE);
        MarketerAssignment assignment = assignments.findByOrgIdAndConsultantId(me.orgId(), consultantId).orElseThrow(OrgNotFoundException::new);
        if (!members.canAct(me, MarketingAssignmentsService.KEY_MANAGE, assignment.getMarketerMemberId())) throw new OrgNotFoundException();
        return assignment;
    }

    private Visibility dto(MarketerAssignment assignment) {
        Set<MarketerAccess.Area> allowed = marketerAccess.allowedAreas(assignment.getOrgId(), assignment);
        List<VisibilityArea> areas = settings.areas().stream().map(d -> new VisibilityArea(d.key(), d.label(), allowed.contains(d.area()), d.standardDefault())).toList();
        return new Visibility(assignment.getConsultantId(), assignment.getMarketerMemberId(), areas);
    }

    private static Set<String> keys(Set<MarketerAccess.Area> areas) {
        Set<String> out = new HashSet<>();
        for (MarketerAccess.Area area : areas) out.add(area.key());
        return Set.copyOf(out);
    }

    private void notifyConsultant(Long orgId, MarketerAssignment assignment, Set<String> before, Set<String> after, Instant now) {
        try {
            String marketer = memberRows.findByOrgIdAndId(orgId, assignment.getMarketerMemberId()).map(OrgMember::getDisplayLabel).filter(s -> s != null && !s.isBlank()).orElse("Your marketer");
            Set<String> added = new HashSet<>(after);
            added.removeAll(before);
            Set<String> removed = new HashSet<>(before);
            removed.removeAll(after);
            String body = changedText(marketer, added, removed);
            consultantFeed.push(
                orgId,
                assignment.getConsultantId(),
                "visibility:" + assignment.getId() + ":" + now.toEpochMilli(),
                CwsNotification.MESSAGE,
                "Your marketer's access changed",
                body,
                CwsNotification.MEDIUM,
                "See my marketer",
                "/w/consultant/marketer",
                "MARKETER_VISIBILITY",
                assignment.getId()
            );
        } catch (RuntimeException e) {
            LOG.warn("Could not notify consultant {} about marketer visibility in org {}", assignment.getConsultantId(), orgId, e);
        }
    }

    private String changedText(String marketer, Set<String> added, Set<String> removed) {
        if (!added.isEmpty() && removed.isEmpty()) return marketer + " can now see " + labels(added) + ".";
        if (added.isEmpty() && !removed.isEmpty()) return marketer + " can no longer see " + labels(removed) + ".";
        if (!added.isEmpty()) return marketer + "'s access now includes " + labels(added) + " and no longer includes " + labels(removed) + ".";
        return marketer + "'s access settings were reviewed and remain unchanged.";
    }

    private String labels(Set<String> keys) {
        List<String> labels = keys.stream().map(settings::definition).filter(java.util.Objects::nonNull).map(MarketerVisibilitySettings.Definition::label).sorted().toList();
        if (labels.size() <= 1) return labels.isEmpty() ? "no additional areas" : labels.get(0);
        return String.join(", ", labels.subList(0, labels.size() - 1)) + " and " + labels.get(labels.size() - 1);
    }
}
