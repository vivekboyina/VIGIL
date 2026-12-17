package com.vigil.reporting;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

final class PostgresTime {
    private PostgresTime() {}

    // Stored check timestamps sit on a microsecond grid. Rounding both query
    // cutoffs up preserves >= from and < to for sub-microsecond API inputs.
    static Instant ceilToMicros(Instant instant) {
        Instant truncated = instant.truncatedTo(ChronoUnit.MICROS);
        return instant.equals(truncated) ? truncated : truncated.plus(1, ChronoUnit.MICROS);
    }
}
