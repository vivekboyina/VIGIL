package com.vigil.monitors.api;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.Retention;
import java.lang.annotation.Target;

import static java.lang.annotation.ElementType.*;
import static java.lang.annotation.RetentionPolicy.RUNTIME;

@Documented
@Constraint(validatedBy = MonitorUrlValidator.class)
@Target({FIELD, METHOD, PARAMETER, RECORD_COMPONENT})
@Retention(RUNTIME)
public @interface MonitorUrl {
    String message() default "Use a public HTTP or HTTPS URL with its standard port and no credentials or fragment.";
    Class<?>[] groups() default {};
    Class<? extends Payload>[] payload() default {};
}
