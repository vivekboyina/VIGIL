package com.vigil.api.error;

public final class RateLimitException extends RuntimeException {
    private final int retryAfterSeconds;

    public RateLimitException(int retryAfterSeconds) {
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public int retryAfterSeconds() {
        return retryAfterSeconds;
    }
}
