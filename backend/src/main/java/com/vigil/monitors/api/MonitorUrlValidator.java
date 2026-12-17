package com.vigil.monitors.api;

import com.vigil.network.PublicHttpTarget;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

public final class MonitorUrlValidator implements ConstraintValidator<MonitorUrl, String> {
    @Override
    public boolean isValid(String value, ConstraintValidatorContext context) {
        return value == null || PublicHttpTarget.parse(value) != null;
    }
}
