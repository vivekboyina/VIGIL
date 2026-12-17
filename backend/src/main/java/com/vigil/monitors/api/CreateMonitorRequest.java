package com.vigil.monitors.api;

import jakarta.validation.constraints.NotNull;

public final class CreateMonitorRequest extends MonitorInput {
    public CreateMonitorRequest() {
        setAlertsEnabled(false);
    }

    @Override
    @NotNull
    public String getName() {
        return super.getName();
    }

    @Override
    @NotNull
    public String getUrl() {
        return super.getUrl();
    }

    @Override
    @NotNull
    public Integer getIntervalSeconds() {
        return super.getIntervalSeconds();
    }

    @Override
    @NotNull
    public Integer getExpectedStatus() {
        return super.getExpectedStatus();
    }
}
