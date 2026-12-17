package com.vigil.checking.api;

import com.vigil.checking.CheckOutcome;
import com.vigil.checking.CheckResult;
import com.vigil.checking.FailureReason;
import java.time.Instant;
import java.util.UUID;

public record CheckResponse(
        UUID id,
        Instant startedAt,
        Instant completedAt,
        long durationMs,
        CheckOutcome outcome,
        Integer statusCode,
        FailureReason failureReason,
        String targetUrl,
        int expectedStatus) {
    public static CheckResponse from(CheckResult source) {
        return new CheckResponse(
                source.getId(),
                source.getStartedAt(),
                source.getCompletedAt(),
                source.getDurationMs(),
                source.getOutcome(),
                source.getStatusCode(),
                source.getFailureReason(),
                source.getTargetUrl(),
                source.getExpectedStatus());
    }
}
