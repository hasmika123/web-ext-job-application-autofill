package com.dossier.api.web.rest.org;

import com.dossier.api.service.ent.authz.Beneficiary;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Declares the licensed feature consumed by an organization handler. The
 * {@link com.dossier.api.config.OrgPermissionInterceptor} resolves the same
 * beneficiary enum as {@link OrgPermissionRequired} and reserves usage before
 * the handler runs.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface RequiresFeature {
    String value();

    Beneficiary beneficiary() default Beneficiary.SELF;

    long quantity() default 0;

    String idempotencyHeader() default "Idempotency-Key";

    String referenceType() default "";

    boolean autoCommit() default true;
}
