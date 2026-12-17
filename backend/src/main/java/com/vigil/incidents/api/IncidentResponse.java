package com.vigil.incidents.api;

import com.vigil.checking.FailureReason;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

public record IncidentResponse(
        UUID id,
        UUID monitorId,
        Instant openedAt,
        Instant recoveredAt,
        FailureReason openingReason,
        long durationMs) {
    public static IncidentResponse from(UUID id, UUID monitorId, Instant openedAt, Instant recoveredAt,
                                        FailureReason openingReason, Instant asOf) {
        Instant end = recoveredAt == null ? asOf : recoveredAt;
        long duration = Math.max(0, Duration.between(openedAt, end).toMillis());
        return new IncidentResponse(id, monitorId, openedAt, recoveredAt, openingReason, duration);
    }
}
