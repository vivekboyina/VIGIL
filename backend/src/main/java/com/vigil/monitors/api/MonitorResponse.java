package com.vigil.monitors.api;

import com.vigil.monitors.Monitor;
import com.vigil.monitors.MonitorState;
import java.time.Instant;
import java.util.UUID;

public record MonitorResponse(
        UUID id,
        String name,
        String url,
        int intervalSeconds,
        int expectedStatus,
        boolean alertsEnabled,
        boolean enabled,
        MonitorState state,
        Instant lastCheckedAt,
        Instant createdAt,
        Instant updatedAt) {
    public static MonitorResponse from(Monitor source) {
        return new MonitorResponse(
                source.getId(),
                source.getName(),
                source.getUrl(),
                source.getIntervalSeconds(),
                source.getExpectedStatus(),
                source.isAlertsEnabled(),
                source.isEnabled(),
                source.getState(),
                source.getLastCheckedAt(),
                source.getCreatedAt(),
                source.getUpdatedAt());
    }
}
