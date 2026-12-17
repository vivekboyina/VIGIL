package com.vigil.checking;

import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.concurrent.TimeUnit;

record ProbeDeadline(long started, long budgetNanos) {
    static ProbeDeadline start(Duration budget) {
        return new ProbeDeadline(System.nanoTime(), budget.toNanos());
    }

    long remainingNanos() throws SocketTimeoutException {
        long remaining = budgetNanos - (System.nanoTime() - started);
        if (remaining <= 0) {
            throw new SocketTimeoutException("Probe deadline elapsed.");
        }
        return remaining;
    }

    int remainingMillis() throws SocketTimeoutException {
        return Math.toIntExact(Math.max(1, TimeUnit.NANOSECONDS.toMillis(remainingNanos())));
    }

    long elapsedMillis() {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
    }
}
