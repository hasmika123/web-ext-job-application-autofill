package com.dossier.api.aop.entitlement;

import com.dossier.api.service.entitlement.EntitlementDecision;
import com.dossier.api.service.entitlement.OrgUsageLedger;
import com.dossier.api.service.entitlement.UsageOutcome;
import com.dossier.api.service.ent.authz.AuthzDecision;
import com.dossier.api.web.rest.org.RequiresFeature;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.http.ResponseEntity;

/** Commits or releases a reservation created by the org feature interceptor. */
@Aspect
@Component
public class UsageCommitAdvice {

    private static final Logger LOG = LoggerFactory.getLogger(UsageCommitAdvice.class);

    private final OrgUsageLedger usage;

    public UsageCommitAdvice(OrgUsageLedger usage) {
        this.usage = usage;
    }

    @Around("@annotation(requiresFeature)")
    public Object settle(ProceedingJoinPoint joinPoint, RequiresFeature requiresFeature) throws Throwable {
        if (!requiresFeature.autoCommit()) return joinPoint.proceed();
        HttpServletRequest request = currentRequest();
        EntitlementDecision decision = request == null ? null : attribute(request, EntitlementDecision.ATTRIBUTE, EntitlementDecision.class);
        if (decision == null || !decision.allowed() || decision.reservationId() == null) {
            return joinPoint.proceed();
        }

        AuthzDecision authz = request == null ? null : attribute(request, AuthzDecision.ATTRIBUTE, AuthzDecision.class);
        Long orgId = authz == null ? null : authz.orgId();
        if (orgId == null) return joinPoint.proceed();
        try {
            Object result = joinPoint.proceed();
            int status = statusOf(result);
            if (status >= 200 && status < 300) {
                usage.commit(orgId, decision.reservationId(), actualQuantity(request, requiresFeature), Instant.now());
            } else {
                usage.release(orgId, decision.reservationId(), "HTTP_" + status, Instant.now());
            }
            return result;
        } catch (Throwable failure) {
            try {
                usage.release(orgId, decision.reservationId(), "FAILED", Instant.now());
            } catch (RuntimeException releaseFailure) {
                LOG.warn("Could not release entitlement reservation {} after handler failure: {}", decision.reservationId(), releaseFailure.getClass().getSimpleName());
            }
            throw failure;
        }
    }

    private static long actualQuantity(HttpServletRequest request, RequiresFeature feature) {
        UsageOutcome outcome = attribute(request, UsageOutcome.ATTRIBUTE, UsageOutcome.class);
        return outcome == null ? feature.quantity() : outcome.actualQuantity();
    }

    private static int statusOf(Object result) {
        if (result instanceof ResponseEntity<?> response) return response.getStatusCode().value();
        return 200;
    }

    private static HttpServletRequest currentRequest() {
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs)) return null;
        return attrs.getRequest();
    }

    private static <T> T attribute(HttpServletRequest request, String name, Class<T> type) {
        Object value = request.getAttribute(name);
        return type.isInstance(value) ? type.cast(value) : null;
    }

}
