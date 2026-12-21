package com.dossier.api.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.dossier.api.domain.enumeration.OrgMemberStatus;
import com.dossier.api.domain.enumeration.OrgPermission;
import com.dossier.api.domain.enumeration.OrgRole;
import com.dossier.api.domain.enumeration.OrgStatus;
import com.dossier.api.service.ent.EnterpriseFeatureFlag;
import com.dossier.api.service.ent.authz.AuthzDecision;
import com.dossier.api.service.ent.authz.AuthzRequest;
import com.dossier.api.service.ent.authz.Beneficiary;
import com.dossier.api.service.entitlement.EntitlementContext;
import com.dossier.api.service.entitlement.EntitlementDecision;
import com.dossier.api.service.entitlement.EntitlementRequest;
import com.dossier.api.service.entitlement.OrganizationEntitlementService;
import com.dossier.api.service.org.OrgAccessService;
import com.dossier.api.service.org.OrgFeatureFlag;
import com.dossier.api.service.org.OrgMembership;
import com.dossier.api.web.rest.org.OrgPermissionRequired;
import com.dossier.api.web.rest.org.RequiresFeature;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerMapping;

class OrgPermissionInterceptorFeatureTest {

    static class Controller {
        @OrgPermissionRequired(value = OrgPermission.MEMBER_ACT_FOR, beneficiary = Beneficiary.PATH_MEMBER)
        @RequiresFeature(value = "ai.resume_tailoring", beneficiary = Beneficiary.PATH_MEMBER, quantity = 2, referenceType = "resume")
        public void feature() {}
    }

    private OrgAccessService access;
    private EnterpriseFeatureFlag enterprise;
    private com.dossier.api.service.ent.authz.AuthorizationService authorization;
    private OrganizationEntitlementService entitlements;
    private OrgPermissionInterceptor interceptor;
    private MockHttpServletRequest request;
    private OrgMembership membership;

    @BeforeEach
    void setUp() {
        access = mock(OrgAccessService.class);
        OrgFeatureFlag flag = mock(OrgFeatureFlag.class);
        when(flag.isEnabled()).thenReturn(true);
        enterprise = mock(EnterpriseFeatureFlag.class);
        when(enterprise.isEnabled(7L)).thenReturn(true);
        authorization = mock(com.dossier.api.service.ent.authz.AuthorizationService.class);
        entitlements = mock(OrganizationEntitlementService.class);
        membership = new OrgMembership(7L, 11L, 12L, "sarah", OrgRole.MARKETER, OrgMemberStatus.ACTIVE, OrgStatus.ACTIVE);
        when(authorization.require(any())).thenAnswer(invocation -> {
            AuthzRequest input = invocation.getArgument(0);
            return AuthzDecision.allow(input.orgId(), membership, input.beneficiaryMemberId(), input.permissionKeys(), Map.of());
        });
        when(entitlements.requireDecision(any())).thenReturn(EntitlementDecision.allow(40L, 38L, null, 900L));
        interceptor = new OrgPermissionInterceptor(access, flag, enterprise, authorization, entitlements);
        request = new MockHttpServletRequest("POST", "/api/orgs/7/consultants/42/resumes/8/tailor");
        request.setAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE, Map.of("orgId", "7", "memberId", "42"));
        request.addHeader("Idempotency-Key", "tailor-1");
    }

    @Test
    void featureAnnotationRunsAfterPermissionAndStoresTheReservation() throws Exception {
        assertThat(interceptor.preHandle(request, new MockHttpServletResponse(), handler())).isTrue();

        ArgumentCaptor<EntitlementRequest> captured = ArgumentCaptor.forClass(EntitlementRequest.class);
        org.mockito.Mockito.verify(entitlements).requireDecision(captured.capture());
        EntitlementRequest input = captured.getValue();
        assertThat(input.context()).isEqualTo(new EntitlementContext.Org(7L, 11L, 42L));
        assertThat(input.featureKey()).isEqualTo("ai.resume_tailoring");
        assertThat(input.quantity()).isEqualTo(2L);
        assertThat(input.idempotencyKey()).isEqualTo("tailor-1");
        assertThat(input.referenceType()).isEqualTo("resume");
        assertThat(input.permissionKey()).isEqualTo("member.act_for");
        assertThat(request.getAttribute(EntitlementDecision.ATTRIBUTE)).isEqualTo(EntitlementDecision.allow(40L, 38L, null, 900L));
    }

    @Test
    void aFeatureRequestWithoutItsConsumingHeaderReturnsTheStableBadRequestReason() throws Exception {
        request = new MockHttpServletRequest("POST", "/api/orgs/7/consultants/42/resumes/8/tailor");
        request.setAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE, Map.of("orgId", "7", "memberId", "42"));
        when(entitlements.requireDecision(any())).thenThrow(new com.dossier.api.service.entitlement.EntitlementException(
            com.dossier.api.service.entitlement.ReasonCode.IDEMPOTENCY_KEY_REQUIRED, Map.of("header", "Idempotency-Key")
        ));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> interceptor.preHandle(request, new MockHttpServletResponse(), handler()))
            .isInstanceOf(com.dossier.api.service.entitlement.EntitlementException.class);
    }

    private static HandlerMethod handler() throws Exception {
        return new HandlerMethod(new Controller(), Controller.class.getMethod("feature"));
    }
}
