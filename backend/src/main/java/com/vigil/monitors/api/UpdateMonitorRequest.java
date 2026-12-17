package com.vigil.monitors.api;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;

public final class UpdateMonitorRequest extends MonitorInput {
    @JsonIgnore
    @AssertTrue(message = "Supply at least one monitor field.")
    public boolean isChangePresent() {
        return getName() != null || getUrl() != null || getIntervalSeconds() != null
                || getExpectedStatus() != null || getAlertsEnabled() != null;
    }
}
