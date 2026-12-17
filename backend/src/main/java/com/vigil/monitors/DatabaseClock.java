package com.vigil.monitors;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
final class DatabaseClock extends Clock {
    private final MonitorRepository monitors;
    private final ZoneId zone;

    @Autowired
    DatabaseClock(MonitorRepository monitors) {
        this(monitors, ZoneOffset.UTC);
    }

    private DatabaseClock(MonitorRepository monitors, ZoneId zone) {
        this.monitors = monitors;
        this.zone = zone;
    }

    @Override
    public ZoneId getZone() {
        return zone;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        Objects.requireNonNull(zone);
        return zone.equals(this.zone) ? this : new DatabaseClock(monitors, zone);
    }

    @Override
    public Instant instant() {
        return monitors.databaseNow();
    }
}
