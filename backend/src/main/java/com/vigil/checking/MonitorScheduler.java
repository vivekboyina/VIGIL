package com.vigil.checking;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
class MonitorScheduler {
    private static final Logger LOG = LoggerFactory.getLogger(MonitorScheduler.class);
    private final HealthCheckService checks;
    private final MonitorWorkerPool workers;

    MonitorScheduler(HealthCheckService checks, MonitorWorkerPool workers) {
        this.checks = checks;
        this.workers = workers;
    }

    @Scheduled(fixedDelay = 1_000)
    void tick() {
        try {
            int capacity = workers.availableSlots();
            if (capacity == 0) {
                return;
            }
            int queued = workers.queuedAttempts();
            int attempts = Math.min(capacity, checks.countDueUpTo(capacity + queued) - queued);
            for (int i = 0; i < attempts; i++) {
                if (!workers.trySubmit()) {
                    break;
                }
            }
        } catch (RuntimeException ex) {
            LOG.warn("Monitor scheduling attempt failed ({})", ex.getClass().getSimpleName());
        }
    }
}
