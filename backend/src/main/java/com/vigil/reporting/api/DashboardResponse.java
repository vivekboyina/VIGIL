package com.vigil.reporting.api;

import java.time.Instant;

public record DashboardResponse(Instant asOf, Counts counts, long openIncidentCount, AnalyticsResponse analytics) {
    public record Counts(long unknown, long up, long down, long paused) {}
}
