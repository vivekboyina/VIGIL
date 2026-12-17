package com.vigil.reporting.api;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import java.time.Duration;
import java.time.Instant;

public record TimeWindow(Instant from, Instant to) {
    private static final Instant FIRST_RFC3339_INSTANT = Instant.parse("0000-01-01T00:00:00Z");
    private static final Instant LAST_RFC3339_INSTANT = Instant.parse("9999-12-31T23:59:59.999999999Z");

    @JsonIgnore
    @AssertTrue(message = "Supply both RFC 3339 bounds in increasing order, at most 30 days apart.")
    public boolean isValidRange() {
        if (from == null || to == null) {
            return from == null && to == null;
        }
        return !from.isBefore(FIRST_RFC3339_INSTANT) && !to.isAfter(LAST_RFC3339_INSTANT)
                && from.isBefore(to) && Duration.between(from, to).compareTo(Duration.ofDays(30)) <= 0;
    }

    public TimeWindow withDefaultEndingAt(Instant now) {
        return from == null && to == null ? new TimeWindow(now.minus(Duration.ofDays(1)), now) : this;
    }
}
