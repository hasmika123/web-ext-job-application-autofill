package com.dossier.api.aop.entitlement;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dossier.api.service.ent.authz.AuthzDecision;
import com.dossier.api.service.entitlement.EntitlementDecision;
import com.dossier.api.service.entitlement.OrgUsageLedger;
import com.dossier.api.web.rest.org.RequiresFeature;
import jakarta.servlet.ServletException;
import java.lang.reflect.Method;
import org.aspectj.lang.ProceedingJoinPoint;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

class UsageCommitAdviceTest {

    static class Controller {
        @RequiresFeature(value = "ai.resume_tailoring", quantity = 2)
        public ResponseEntity<String> success() { return ResponseEntity.status(201).body("ok"); }

        @RequiresFeature(value = "ai.resume_tailoring", quantity = 2)
        public ResponseEntity<String> bad() { return ResponseEntity.badRequest().build(); }
    }

    private OrgUsageLedger usage;
    private UsageCommitAdvice advice;
    private MockHttpServletRequest request;

    @BeforeEach
    void setUp() {
        usage = mock(OrgUsageLedger.class);
        advice = new UsageCommitAdvice(usage);
        request = new MockHttpServletRequest();
        request.setAttribute(EntitlementDecision.ATTRIBUTE, EntitlementDecision.allow(40L, 38L, null, 900L));
        request.setAttribute(AuthzDecision.ATTRIBUTE, AuthzDecision.allow(7L, null, null, java.util.List.of(), java.util.Map.of()));
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    @AfterEach
    void clearRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void successfulTwoHundredResponseCommitsTheReservedQuantity() throws Throwable {
        ProceedingJoinPoint joinPoint = mock(ProceedingJoinPoint.class);
        when(joinPoint.proceed()).thenReturn(ResponseEntity.status(201).body("ok"));

        advice.settle(joinPoint, annotation("success"));

        verify(usage).commit(org.mockito.ArgumentMatchers.eq(7L), org.mockito.ArgumentMatchers.eq(900L), org.mockito.ArgumentMatchers.eq(2L), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void nonTwoHundredResponseReleasesTheReservation() throws Throwable {
        ProceedingJoinPoint joinPoint = mock(ProceedingJoinPoint.class);
        when(joinPoint.proceed()).thenReturn(ResponseEntity.badRequest().build());

        advice.settle(joinPoint, annotation("bad"));

        verify(usage).release(org.mockito.ArgumentMatchers.eq(7L), org.mockito.ArgumentMatchers.eq(900L), org.mockito.ArgumentMatchers.eq("HTTP_400"), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void handlerFailureReleasesAndPreservesTheOriginalFailure() throws Throwable {
        ProceedingJoinPoint joinPoint = mock(ProceedingJoinPoint.class);
        ServletException failure = new ServletException("handler failed");
        when(joinPoint.proceed()).thenThrow(failure);

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> advice.settle(joinPoint, annotation("success")))
            .isSameAs(failure);
        verify(usage).release(org.mockito.ArgumentMatchers.eq(7L), org.mockito.ArgumentMatchers.eq(900L), org.mockito.ArgumentMatchers.eq("FAILED"), org.mockito.ArgumentMatchers.any());
    }

    private static RequiresFeature annotation(String method) throws Exception {
        Method target = Controller.class.getMethod(method);
        return target.getAnnotation(RequiresFeature.class);
    }
}
