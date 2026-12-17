package com.vigil.reporting.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record AnalyticsResponse(Instant from, Instant to, long totalChecks, long upChecks, long downChecks,
                                BigDecimal uptimePercent, BigDecimal avgDurationMs, Long minDurationMs,
                                Long maxDurationMs, BigDecimal p95DurationMs, List<Bucket> buckets) {
    public AnalyticsResponse {
        buckets = List.copyOf(buckets);
    }

    public record Bucket(Instant from, Instant to, long totalChecks, long upChecks, long downChecks,
                         BigDecimal uptimePercent, BigDecimal avgDurationMs, Long minDurationMs,
                         Long maxDurationMs, BigDecimal p95DurationMs) {}
}
