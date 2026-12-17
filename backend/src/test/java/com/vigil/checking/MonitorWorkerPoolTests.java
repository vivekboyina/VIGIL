package com.vigil.checking;

import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MonitorWorkerPoolTests {
    @Test
    void capsActiveWorkersAndQueueAndRejectsWithoutRunningOnTheCaller() throws Exception {
        HealthCheckService checks = mock(HealthCheckService.class);
        var running = new CountDownLatch(8);
        var release = new CountDownLatch(1);
        var completed = new CountDownLatch(16);
        var active = new AtomicInteger();
        var peak = new AtomicInteger();
        when(checks.checkNextDue()).thenAnswer(call -> {
            assertThat(Thread.currentThread().getName()).startsWith("vigil-monitor-");
            peak.accumulateAndGet(active.incrementAndGet(), Math::max);
            running.countDown();
            try {
                assertThat(release.await(10, TimeUnit.SECONDS)).isTrue();
                return Optional.empty();
            } finally {
                active.decrementAndGet();
                completed.countDown();
            }
        });
        var pool = new MonitorWorkerPool(checks);
        try {
            submit(pool, 8);
            assertThat(running.await(5, TimeUnit.SECONDS)).isTrue();
            submit(pool, 8);
            assertThat(pool.queuedAttempts()).isEqualTo(8);
            assertThat(pool.availableSlots()).isZero();
            assertThat(pool.trySubmit()).isFalse();
            assertThat(active).hasValue(8);
            release.countDown();
            assertThat(completed.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(peak).hasValue(8);
            verify(checks, times(16)).checkNextDue();
        } finally {
            release.countDown();
            pool.shutdown();
        }
    }

    @Test
    void shutdownStopsAdmissionDiscardsQueuedAttemptsAndWaitsForActiveChecks() throws Exception {
        HealthCheckService checks = mock(HealthCheckService.class);
        var started = new CountDownLatch(8);
        var release = new CountDownLatch(1);
        var finished = new CountDownLatch(8);
        when(checks.checkNextDue()).thenAnswer(call -> {
            started.countDown();
            assertThat(release.await(10, TimeUnit.SECONDS)).isTrue();
            finished.countDown();
            return Optional.empty();
        });
        var pool = new MonitorWorkerPool(checks);
        try (var stopper = Executors.newSingleThreadExecutor()) {
            try {
                submit(pool, 8);
                assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
                submit(pool, 8);
                var closed = stopper.submit(pool::shutdown);
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
                while (pool.queuedAttempts() != 0 && System.nanoTime() < deadline) {
                    Thread.sleep(10);
                }
                assertThat(pool.queuedAttempts()).isZero();
                assertThat(pool.trySubmit()).isFalse();
                assertThat(closed.isDone()).isFalse();
                release.countDown();
                closed.get(5, TimeUnit.SECONDS);
                assertThat(finished.getCount()).isZero();
                verify(checks, times(8)).checkNextDue();
            } finally {
                release.countDown();
                pool.shutdown();
            }
        }
    }

    private static void submit(MonitorWorkerPool pool, int count) {
        for (int i = 0; i < count; i++) {
            assertThat(pool.trySubmit()).isTrue();
        }
    }
}
