package com.dossier.api.service.ent.consultantws;

import com.dossier.api.domain.InterviewPrepPlan;
import com.dossier.api.domain.ent.talent.ClientRequirement;
import com.dossier.api.domain.ent.talent.ConsultantProfile;
import com.dossier.api.domain.ent.talent.OrgResume;
import com.dossier.api.domain.ent.talent.TalentApplication;
import com.dossier.api.domain.ent.talent.TalentInterview;
import com.dossier.api.repository.InterviewPrepPlanRepository;
import com.dossier.api.repository.ent.talent.ClientRequirementRepository;
import com.dossier.api.repository.ent.talent.OrgResumeRepository;
import com.dossier.api.repository.ent.talent.TalentApplicationRepository;
import com.dossier.api.repository.ent.talent.TalentInterviewRepository;
import com.dossier.api.service.AiBudgetService;
import com.dossier.api.service.ResumeDocService;
import com.dossier.api.service.ai.AiProvider;
import com.dossier.api.service.ai.AiProviderException;
import com.dossier.api.service.ai.AiResult;
import com.dossier.api.service.ai.AiTask;
import com.dossier.api.service.ai.prompts.InterviewPrompts;
import com.dossier.api.service.AiMeteringService;
import com.dossier.api.service.ent.consultantws.InterviewPrepDTO.AiPlan;
import com.dossier.api.service.ent.consultantws.InterviewPrepDTO.AiPlanRequest;
import com.dossier.api.service.ent.consultantws.InterviewPrepDTO.AiPlanResponse;
import com.dossier.api.service.org.OrgException;
import com.dossier.api.service.org.OrgMembership;
import com.dossier.api.service.org.OrgNotFoundException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Generates and stores a consultant-owned, text-only AI preparation plan for one own org interview. */
@Service
public class InterviewPrepAiService {

    private static final int MAX_REQUIREMENT_TEXT = 12_000;
    private static final int MAX_RESUME_TEXT = 18_000;

    private final ConsultantHomeService gate;
    private final TalentInterviewRepository interviews;
    private final TalentApplicationRepository applications;
    private final ClientRequirementRepository requirements;
    private final OrgResumeRepository resumes;
    private final ResumeDocService resumeDocs;
    private final InterviewPrepPlanRepository plans;
    private final InterviewPrepEntitlementService entitlement;
    private final AiBudgetService budget;
    private final AiProvider router;
    private final AiMeteringService metering;
    private final ObjectMapper mapper;
    private final InterviewPrepPlanParser parser;
    private final Clock clock;

    @Autowired
    public InterviewPrepAiService(
        ConsultantHomeService gate,
        TalentInterviewRepository interviews,
        TalentApplicationRepository applications,
        ClientRequirementRepository requirements,
        OrgResumeRepository resumes,
        ResumeDocService resumeDocs,
        InterviewPrepPlanRepository plans,
        InterviewPrepEntitlementService entitlement,
        AiBudgetService budget,
        AiProvider router,
        AiMeteringService metering,
        ObjectMapper mapper
    ) {
        this(gate, interviews, applications, requirements, resumes, resumeDocs, plans, entitlement, budget, router, metering, mapper, Clock.systemUTC());
    }

    InterviewPrepAiService(
        ConsultantHomeService gate,
        TalentInterviewRepository interviews,
        TalentApplicationRepository applications,
        ClientRequirementRepository requirements,
        OrgResumeRepository resumes,
        ResumeDocService resumeDocs,
        InterviewPrepPlanRepository plans,
        InterviewPrepEntitlementService entitlement,
        AiBudgetService budget,
        AiProvider router,
        AiMeteringService metering,
        ObjectMapper mapper,
        Clock clock
    ) {
        this.gate = gate;
        this.interviews = interviews;
        this.applications = applications;
        this.requirements = requirements;
        this.resumes = resumes;
        this.resumeDocs = resumeDocs;
        this.plans = plans;
        this.entitlement = entitlement;
        this.budget = budget;
        this.router = router;
        this.metering = metering;
        this.mapper = mapper;
        this.parser = new InterviewPrepPlanParser(mapper);
        this.clock = clock;
    }

    @Transactional
    public AiPlanResponse generate(OrgMembership me, Long interviewId, AiPlanRequest request) {
        ConsultantProfile consultant = gate.requireSelf(me);
        if (me.userId() == null || interviewId == null) throw new OrgNotFoundException();
        if (request == null || !Boolean.TRUE.equals(request.consent())) {
            throw OrgException.coded(422, "AI_CONSENT_REQUIRED", "Confirm that Kiwiply may send the requirement and approved resume text to the AI provider.", java.util.Map.of());
        }

        TalentInterview slot = interviews.findByOrgIdAndId(me.orgId(), interviewId).orElseThrow(OrgNotFoundException::new);
        if (!consultant.getId().equals(slot.getConsultantId()) || !"SCHEDULED".equals(slot.getStatus()) || slot.getScheduledAt() == null || !slot.getScheduledAt().isAfter(Instant.now(clock))) {
            throw new OrgNotFoundException();
        }
        TalentApplication application = slot.getApplicationId() == null
            ? null
            : applications.findByOrgIdAndId(me.orgId(), slot.getApplicationId()).orElse(null);
        if (application == null || !consultant.getId().equals(application.getConsultantId())) throw new OrgNotFoundException();
        ClientRequirement requirement = requirements.findByOrgIdAndId(me.orgId(), application.getRequirementId()).orElseThrow(OrgNotFoundException::new);
        OrgResume resume = resumeFor(me.orgId(), consultant.getId(), application.getResumeId());
        if (resume == null || resume.getResumeId() == null) {
            throw OrgException.coded(409, "NO_APPROVED_RESUME", "Choose an approved resume before generating interview preparation.", java.util.Map.of());
        }

        String requirementText = clip((requirement.getTitle() + "\n" + value(requirement.getDescriptionText())).strip(), MAX_REQUIREMENT_TEXT);
        String resumeText;
        try {
            resumeText = clip(resumeDocs.text(resume.getResumeId()), MAX_RESUME_TEXT);
        } catch (RuntimeException e) {
            throw OrgException.coded(409, "NO_APPROVED_RESUME", "The approved resume document is not available yet.", java.util.Map.of());
        }

        String attemptId = attemptId(request.attemptId(), interviewId);
        InterviewPrepEntitlementService.Decision decision = entitlement.reserve(me, consultant, attemptId, Instant.now(clock));
        try {
            AiBudgetService.Decision ai = budget.decide(me.login(), AiTask.PREP);
            if (ai.verdict() == AiBudgetService.Verdict.TASK_DISABLED) throw OrgException.coded(409, "AI_DISABLED", "AI interview preparation is currently unavailable.", java.util.Map.of());
            if (ai.verdict() != AiBudgetService.Verdict.OK) throw OrgException.coded(402, "AI_BUDGET_EXHAUSTED", "Your organization's AI budget cannot run interview preparation right now.", java.util.Map.of("featureKey", InterviewPrepEntitlementService.FEATURE));

            String prompt = InterviewPrompts.plan(requirementText, resumeText, value(slot.getMode()), value(slot.getRoundLabel()));
            AiResult result = router.generate(AiTask.PREP, ai.model(), prompt, "", decision.aiContext());
            metering.recordWithContext(AiTask.PREP, result, decision.aiContext());
            AiPlan plan = parser.parse(result.text());

            InterviewPrepPlan row = new InterviewPrepPlan();
            row.setUserId(me.userId());
            row.setSlotId(slot.getId());
            row.setInterviewId(slot.getPersonalInterviewId());
            row.setPlanJson(write(plan));
            row.setModel(result.model());
            row.setCreatedAt(Instant.now(clock));
            plans.save(row);
            entitlement.commit(me, decision, Instant.now(clock));
            return new AiPlanResponse(slot.getId(), row.getCreatedAt(), plan);
        } catch (AiProviderException e) {
            entitlement.release(me, decision, "PROVIDER_FAILED", Instant.now(clock));
            throw OrgException.coded(502, "AI_UNAVAILABLE", "The AI provider could not generate interview preparation. Try again.", java.util.Map.of());
        } catch (IllegalArgumentException e) {
            entitlement.release(me, decision, "INVALID_RESPONSE", Instant.now(clock));
            throw OrgException.coded(502, "AI_INVALID_RESPONSE", "The AI provider returned an unusable interview-prep plan. Try again.", java.util.Map.of());
        } catch (RuntimeException e) {
            entitlement.release(me, decision, "FAILED", Instant.now(clock));
            throw e;
        }
    }

    private OrgResume resumeFor(Long orgId, Long consultantId, Long requestedResumeId) {
        List<OrgResume> rows = resumes.findByOrgIdAndConsultantId(orgId, consultantId).stream()
            .filter(r -> !r.isArchived() && "APPROVED".equals(r.getApprovalStatus()) && r.getResumeId() != null)
            .sorted(Comparator.comparing(OrgResume::isPrimaryForOrg).reversed().thenComparing(OrgResume::getUpdatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
            .toList();
        if (requestedResumeId != null) {
            OrgResume selected = rows.stream().filter(r -> requestedResumeId.equals(r.getResumeId())).findFirst().orElse(null);
            if (selected != null) return selected;
        }
        return rows.stream().findFirst().orElse(null);
    }

    private String write(AiPlan plan) {
        try {
            return mapper.writeValueAsString(plan);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not store the interview-prep plan", e);
        }
    }

    private static String attemptId(String supplied, Long interviewId) {
        String value = supplied == null || supplied.isBlank() ? interviewId + ":" + UUID.randomUUID() : supplied.strip();
        if (value.length() > 80) throw OrgException.invalid("attemptId", "must be at most 80 characters");
        return value;
    }

    private static String clip(String text, int max) {
        if (text == null || text.isBlank()) return "(not provided)";
        String value = text.strip();
        return value.length() <= max ? value : value.substring(0, max);
    }

    private static String value(String value) {
        return value == null || value.isBlank() ? "not specified" : value.strip();
    }
}
