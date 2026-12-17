package com.vigil.checking;

import jakarta.annotation.PreDestroy;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
class MonitorWorkerPool {
    private static final Logger LOG = LoggerFactory.getLogger(MonitorWorkerPool.class);
    static final int QUEUE_CAPACITY = 8;

    private final HealthCheckService checks;
    private final ThreadPoolExecutor executor = new ThreadPoolExecutor(
            HttpProbe.MAX_PROBES, HttpProbe.MAX_PROBES, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(QUEUE_CAPACITY),
            Thread.ofPlatform().name("vigil-monitor-", 1).factory(),
            new ThreadPoolExecutor.AbortPolicy());

    MonitorWorkerPool(HealthCheckService checks) {
        this.checks = checks;
    }

    int availableSlots() {
        if (executor.isShutdown()) {
            return 0;
        }
        return HttpProbe.MAX_PROBES - executor.getActiveCount() + executor.getQueue().remainingCapacity();
    }

    int queuedAttempts() {
        return executor.getQueue().size();
    }

    boolean trySubmit() {
        try {
            executor.execute(this::checkNextMonitor);
            return true;
        } catch (RejectedExecutionException ex) {
            return false; // PostgreSQL retains due work. Never run a rejected probe on the scheduler thread.
        }
    }

    private void checkNextMonitor() {
        if (executor.isShutdown()) {
            return;
        }
        try {
            checks.checkNextDue();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException ex) {
            LOG.warn("Monitor worker attempt failed ({})", ex.getClass().getSimpleName());
        }
    }

    @PreDestroy
    void shutdown() {
        executor.shutdown();
        executor.getQueue().clear(); // Queued attempts haven't claimed a monitor.
        try {
            if (!executor.awaitTermination(15, TimeUnit.SECONDS)) {
                executor.shutdownNow();
                if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
                    LOG.warn("Monitor workers are still stopping. Abandoned claims will expire.");
                }
            }
        } catch (InterruptedException ex) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
