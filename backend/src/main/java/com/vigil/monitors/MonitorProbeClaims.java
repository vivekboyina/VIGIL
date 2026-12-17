package com.vigil.monitors;

import com.vigil.api.error.ResourceNotFoundException;
import com.vigil.checking.CheckOutcome;
import com.vigil.identity.security.CurrentUser;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
@Transactional(propagation = Propagation.MANDATORY)
public class MonitorProbeClaims {
    private final MonitorRepository monitors;
    private final Clock clock;

    MonitorProbeClaims(MonitorRepository monitors, Clock clock) {
        this.monitors = monitors;
        this.clock = clock;
    }

    public Optional<Lease> claim(CurrentUser owner, UUID id) {
        Monitor monitor = monitors.lockOwned(id, owner.id()).orElseThrow(ResourceNotFoundException::new);
        return claim(monitor, clock.instant());
    }

    public Optional<Lease> claimNext() {
        Instant now = clock.instant();
        return monitors.lockNextDue(now).flatMap(monitor -> claim(monitor, now));
    }

    public int countDueUpTo(int limit) {
        return monitors.countDueUpTo(clock.instant(), limit);
    }

    private Optional<Lease> claim(Monitor monitor, Instant now) {
        UUID token = UUID.randomUUID();
        if (!monitor.claimCheck(token, now)) {
            return Optional.empty();
        }
        return Optional.of(new Lease(monitor.getId(), monitor.getOwner().getId(), token, monitor.getUrl(),
                monitor.getExpectedStatus(), now));
    }

    public Optional<Accepted> complete(Lease lease, CheckOutcome outcome) {
        return monitors.lockOwned(lease.monitorId(), lease.ownerId()).flatMap(monitor -> {
            Instant now = clock.instant();
            return monitor.completeCheck(lease.token(), outcome, now)
                    ? Optional.of(new Accepted(monitor, now))
                    : Optional.empty();
        });
    }

    public void release(Lease lease) {
        monitors.lockOwned(lease.monitorId(), lease.ownerId()).ifPresent(monitor -> monitor.releaseCheck(lease.token()));
    }

    public record Lease(UUID monitorId, UUID ownerId, UUID token, String url, int expectedStatus, Instant startedAt) {
        @Override
        public String toString() {
            return "Lease[monitorId=" + monitorId + ", startedAt=" + startedAt + "]";
        }
    }

    public record Accepted(Monitor monitor, Instant completedAt) {}
}
