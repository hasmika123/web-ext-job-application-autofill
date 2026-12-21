package com.dossier.api.web.rest.errors;

import com.dossier.api.service.entitlement.EntitlementException;
import com.dossier.api.service.entitlement.ReasonCode;
import org.springframework.http.HttpStatus;
import org.springframework.web.ErrorResponseException;
import tech.jhipster.web.rest.errors.ProblemDetailWithCause.ProblemDetailWithCauseBuilder;

/** HTTP rendering for the organization entitlement boundary. */
@SuppressWarnings("java:S110")
public class EntitlementProblemException extends ErrorResponseException {

    private static final long serialVersionUID = 1L;

    public EntitlementProblemException(EntitlementException cause) {
        super(HttpStatus.valueOf(cause.reasonCode().httpStatus()), build(cause), cause);
    }

    private static org.springframework.http.ProblemDetail build(EntitlementException cause) {
        ReasonCode reason = cause.reasonCode();
        var builder = ProblemDetailWithCauseBuilder.instance()
            .withStatus(reason.httpStatus())
            .withType(ErrorConstants.DEFAULT_TYPE);
        if (reason.httpStatus() == 404) {
            builder.withTitle("Not found").withProperty("code", "NOT_FOUND").withProperty("message", "error.org");
        } else {
            builder.withTitle(reason.name()).withProperty("code", reason.name()).withProperty("message", "error.entitlement");
            cause.details().forEach(builder::withProperty);
        }
        return builder.build();
    }
}
