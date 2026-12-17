package com.vigil.monitors.api;

import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

public abstract class MonitorInput {
    @Size(min = 1, max = 80)
    private String name;

    @MonitorUrl
    private String url;

    @Min(60) @Max(86400)
    private Integer intervalSeconds;

    @Min(200) @Max(599)
    private Integer expectedStatus;

    private Boolean alertsEnabled;

    public String getName() {
        return name;
    }

    @JsonSetter(nulls = Nulls.FAIL)
    public void setName(String name) {
        this.name = name.strip();
    }

    public String getUrl() {
        return url;
    }

    @JsonSetter(nulls = Nulls.FAIL)
    public void setUrl(String url) {
        this.url = url;
    }

    public Integer getIntervalSeconds() {
        return intervalSeconds;
    }

    @JsonSetter(nulls = Nulls.FAIL)
    public void setIntervalSeconds(Integer intervalSeconds) {
        this.intervalSeconds = intervalSeconds;
    }

    public Integer getExpectedStatus() {
        return expectedStatus;
    }

    @JsonSetter(nulls = Nulls.FAIL)
    public void setExpectedStatus(Integer expectedStatus) {
        this.expectedStatus = expectedStatus;
    }

    public Boolean getAlertsEnabled() {
        return alertsEnabled;
    }

    @JsonSetter(nulls = Nulls.FAIL)
    public void setAlertsEnabled(Boolean alertsEnabled) {
        this.alertsEnabled = alertsEnabled;
    }
}
