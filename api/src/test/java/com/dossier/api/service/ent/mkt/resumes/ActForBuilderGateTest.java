package com.dossier.api.service.ent.mkt.resumes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.dossier.api.domain.ResumeAiProposal;
import com.dossier.api.domain.User;
import com.dossier.api.domain.ent.talent.ConsultantProfile;
import com.dossier.api.domain.ent.talent.OrgResume;
import com.dossier.api.domain.enumeration.OrgMemberStatus;
import com.dossier.api.domain.enumeration.OrgRole;
import com.dossier.api.domain.org.OrgMember;
import com.dossier.api.repository.ResumeAiProposalRepository;
import com.dossier.api.repository.UserRepository;
import com.dossier.api.repository.ent.talent.ConsultantProfileRepository;
import com.dossier.api.repository.ent.talent.OrgResumeRepository;
import com.dossier.api.repository.org.OrgMemberRepository;
import com.dossier.api.service.dto.ResumeBuilderConfigDTO;
import com.dossier.api.service.ent.TenantContext;
import com.dossier.api.service.ent.TenantContextHolder;
import com.dossier.api.service.ent.authz.AuthorizationService;
import com.dossier.api.service.org.OrgAccessService;
import com.dossier.api.service.org.OrgMembership;
import com.dossier.api.service.org.OrgNotFoundException;
import com.dossier.api.service.ent.mkt.MktScope;
import com.dossier.api.service.ent.resumes.OrgResumePolicy;
import com.dossier.api.service.resume.ResumeActAs;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** The act-for allow-list and the capabilities of each mode: what the web hides is exactly what the API refuses. */
class ActForBuilderGateTest {

    @AfterEach
    void clear() {
        TenantContextHolder.clear();
    }

    @Test
    void onlyTheEditingRoutesOfTheNamedResumeAreAllowed() {
        for (String ok : new String[] { "GET /doc", "PUT /doc", "PATCH /doc/template", "PATCH /doc/theme", "GET /meta", "GET /lineage", "GET /doc/versions", "GET /doc/versions/3/text", "GET /doc/pdf-status", "POST /doc/pdf-now" }) {
            String[] p = ok.split(" ");
            assertThat(ActForBuilderGate.allows(p[0], "/api/profile/resumes/42" + p[1], 42L)).as(ok).isTrue();
            assertThat(ActForBuilderGate.allows(p[0], "/api/profile/resumes/42" + p[1], 43L)).as(ok + " of another resume").isFalse();
        }
        assertThat(ActForBuilderGate.allows("GET", "/api/profile/resume-builder/config", 42L)).isTrue();
    }

    @Test
    void sharingDeleteSetPrimaryCheckpointsRestoresAndTheBroadAiRoutesAreNeverAllowed() {
        assertThat(ActForBuilderGate.allows("POST", "/api/profile/resumes/42/access/link", 42L)).isFalse();
        assertThat(ActForBuilderGate.allows("POST", "/api/profile/resumes/42/access", 42L)).isFalse();
        assertThat(ActForBuilderGate.allows("DELETE", "/api/profile/resumes/42", 42L)).isFalse();
        assertThat(ActForBuilderGate.allows("PATCH", "/api/profile/resumes/42/meta", 42L)).isFalse();
        assertThat(ActForBuilderGate.allows("POST", "/api/profile/resumes/42/doc/checkpoint", 42L)).isFalse();
        assertThat(ActForBuilderGate.allows("POST", "/api/profile/resumes/42/doc/versions/1/restore", 42L)).isFalse();
        assertThat(ActForBuilderGate.allows("POST", "/api/profile/resumes/42/ai/summary", 42L)).isFalse();
        assertThat(ActForBuilderGate.allows("POST", "/api/profile/resumes/42/ai/suggestions", 42L)).isFalse();
        assertThat(ActForBuilderGate.allows("GET", "/api/profile/resumes/42/original", 42L)).isFalse();
        assertThat(ActForBuilderGate.allows("POST", "/api/profile/resumes/built", 42L)).isFalse();
        assertThat(ActForBuilderGate.allows("GET", "/api/profile/resumes/42/doc/../access", 42L)).isFalse();
    }

    @Test
    void selectedLineAiRewriteAndItsProposalReviewAreTheOnlyActForAiRoutes() {
        assertThat(ActForBuilderGate.allows("POST", "/api/profile/resumes/42/ai/rewrite", 42L)).isTrue();
        assertThat(ActForBuilderGate.allows("GET", "/api/profile/resumes/42/ai/proposals", 42L)).isTrue();
        assertThat(ActForBuilderGate.allows("POST", "/api/profile/ai/proposals/9/apply", 42L)).isTrue();
        assertThat(ActForBuilderGate.allows("POST", "/api/profile/ai/proposals/9/dismiss", 42L)).isTrue();
        assertThat(ActForBuilderGate.allows("POST", "/api/profile/resumes/42/ai/summary", 42L)).isFalse();
        assertThat(ActForBuilderGate.allows("POST", "/api/profile/resumes/42/ai/suggestions", 42L)).isFalse();
    }

    @Test
    void theShareLinkSettingOnlyEverTurnsShareLinksOnForAConsultant() {
        // personal: always on, the setting is irrelevant
        assertThat(OrgResumePolicy.capabilities(false).shareLinks()).isTrue();
        OrgResumePolicy.refuseSharingInOrganization(false);

        TenantContextHolder.set(TenantContext.tenant(5L, null, "acme.kiwiply.com"));
        assertThat(OrgResumePolicy.capabilities(false).shareLinks()).as("consultant, setting off (the default)").isFalse();
        assertThat(OrgResumePolicy.capabilities(true).shareLinks()).as("consultant, setting on").isTrue();
        assertThatThrownBy(() -> OrgResumePolicy.refuseSharingInOrganization(false)).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        OrgResumePolicy.refuseSharingInOrganization(true);

        User owner = new User();
        owner.setLogin("consultant");
        ResumeActAs.Scope scope = new ResumeActAs.Scope(5L, "marketer", 1L);
        assertThat(ResumeActAs.run(owner, scope, () -> OrgResumePolicy.capabilities(true)).shareLinks()).as("act-for, setting on").isFalse();
        assertThatThrownBy(() -> ResumeActAs.run(owner, scope, () -> {
            OrgResumePolicy.refuseSharingInOrganization(true);
            return null;
        })).as("act-for is refused whatever the setting says").isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
    }

    @Test
    void capabilitiesFollowTheModeOfTheRequest() {
        assertThat(OrgResumePolicy.mode()).isEqualTo(OrgResumePolicy.Mode.PERSONAL);
        ResumeBuilderConfigDTO.BuilderCapabilities personal = OrgResumePolicy.capabilities();
        assertThat(personal.mode()).isEqualTo("personal");
        assertThat(personal.shareLinks() && personal.deleteResume() && personal.archiveResume() && personal.setPrimary() && personal.ai()).isTrue();

        TenantContextHolder.set(TenantContext.tenant(5L, null, "acme.kiwiply.com"));
        ResumeBuilderConfigDTO.BuilderCapabilities consultant = OrgResumePolicy.capabilities();
        assertThat(consultant.mode()).isEqualTo("consultant");
        assertThat(consultant.shareLinks() || consultant.deleteResume() || consultant.archiveResume() || consultant.setPrimary() || consultant.ai() || consultant.tailor()).isFalse();
        assertThat(consultant.rename() && consultant.duplicate() && consultant.versionRestore() && consultant.downloadOriginal()).isTrue();

        User owner = new User();
        owner.setLogin("consultant");
        ResumeBuilderConfigDTO.BuilderCapabilities actFor = ResumeActAs.run(owner, new ResumeActAs.Scope(5L, "marketer", 1L), OrgResumePolicy::capabilities);
        assertThat(actFor.mode()).isEqualTo("marketer-act-for");
        assertThat(actFor.approvalNotice()).isEqualTo("Pending consultant approval");
        assertThat(actFor.shareLinks() || actFor.deleteResume() || actFor.archiveResume() || actFor.setPrimary() || actFor.rename() || actFor.duplicate() || actFor.versionRestore() || actFor.downloadOriginal() || actFor.ai() || actFor.tailor()).isFalse();
    }

    @Test
    void anActForSessionExposesOnlySelectedLineAiWhenTheConsultantLicenceAllowsIt() {
        User owner = new User();
        owner.setLogin("consultant");
        ResumeBuilderConfigDTO.BuilderCapabilities actFor = ResumeActAs.run(
            owner,
            new ResumeActAs.Scope(5L, "marketer", 1L),
            () -> OrgResumePolicy.capabilities(false, true, true)
        );

        assertThat(actFor.mode()).isEqualTo("marketer-act-for");
        assertThat(actFor.ai()).isTrue();
        assertThat(actFor.tailor()).isFalse();
        assertThat(actFor.approvalNotice()).isEqualTo("Pending consultant approval");
    }

    @Test
    void globalProposalReviewMustBelongToTheNamedResumeAndTheActingMarketer() {
        OrgAccessService access = mock(OrgAccessService.class);
        MktScope scope = mock(MktScope.class);
        AuthorizationService authorization = mock(AuthorizationService.class);
        OrgResumeRepository orgResumes = mock(OrgResumeRepository.class);
        ConsultantProfileRepository consultants = mock(ConsultantProfileRepository.class);
        OrgMemberRepository members = mock(OrgMemberRepository.class);
        UserRepository users = mock(UserRepository.class);
        ResumeAiProposalRepository proposals = mock(ResumeAiProposalRepository.class);

        OrgMembership actor = new OrgMembership(5L, 1L, 10L, "marketer", OrgRole.MARKETER, OrgMemberStatus.ACTIVE, null);
        when(access.resolve(5L)).thenReturn(Optional.of(actor));
        when(scope.resolve(actor, MktResumesService.EDIT_KEY)).thenReturn(new MktScope.View(5L, 1L, true, Set.of()));

        OrgResume link = new OrgResume();
        link.setId(3L);
        link.setOrgId(5L);
        link.setConsultantId(7L);
        link.setResumeId(42L);
        when(orgResumes.findByOrgIdAndId(5L, 3L)).thenReturn(Optional.of(link));

        ConsultantProfile consultant = new ConsultantProfile();
        consultant.setMemberId(8L);
        consultant.setStatus("ACTIVE");
        when(consultants.findByOrgIdAndId(5L, 7L)).thenReturn(Optional.of(consultant));

        OrgMember seat = new OrgMember();
        seat.setStatus(OrgMemberStatus.ACTIVE);
        seat.setUserId(9L);
        when(members.findByOrgIdAndId(5L, 8L)).thenReturn(Optional.of(seat));

        User owner = new User();
        owner.setId(9L);
        owner.setLogin("consultant");
        owner.setOrgId(5L);
        owner.setActivated(true);
        when(users.findById(9L)).thenReturn(Optional.of(owner));

        ResumeAiProposal proposal = new ResumeAiProposal();
        proposal.setUser(owner);
        proposal.setResumeId(42L);
        proposal.setTask("rewrite");
        proposal.setActorLogin("marketer");
        when(proposals.findByIdAndUserId(99L, 9L)).thenReturn(Optional.of(proposal));

        ActForBuilderGate gate = new ActForBuilderGate(access, scope, authorization, orgResumes, consultants, members, users, proposals);
        assertThat(gate.authorize(5L, 5L, "3", "POST", "/api/profile/ai/proposals/99/apply").resumeId()).isEqualTo(42L);

        proposal.setResumeId(43L);
        assertThatThrownBy(() -> gate.authorize(5L, 5L, "3", "POST", "/api/profile/ai/proposals/99/apply"))
            .isInstanceOf(OrgNotFoundException.class);
    }
}
