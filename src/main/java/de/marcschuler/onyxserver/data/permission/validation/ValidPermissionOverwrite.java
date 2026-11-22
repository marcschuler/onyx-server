package de.marcschuler.onyxserver.data.permission.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Checks the rules of a single {@link de.marcschuler.onyxserver.data.permission.PermissionOverwrite}
 * that need no database access. Rules spanning several rows (one row per scope and subject,
 * contradicting tags, escalation) are checked in the service.
 */
@Documented
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = PermissionOverwriteValidator.class)
public @interface ValidPermissionOverwrite {

    String message() default "invalid permission overwrite";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
