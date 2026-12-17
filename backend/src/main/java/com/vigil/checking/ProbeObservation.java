package com.vigil.checking;

record ProbeObservation(long durationMs, Integer statusCode, FailureReason failureReason) {
    CheckOutcome outcome() {
        return failureReason == null ? CheckOutcome.UP : CheckOutcome.DOWN;
    }
}
