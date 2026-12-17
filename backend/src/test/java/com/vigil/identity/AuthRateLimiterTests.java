package com.vigil.identity;

import com.vigil.api.error.RateLimitException;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AuthRateLimiterTests {
    @Test
    void throttlesOneAccountAcrossSourcesUntilNextWindow() {
        var seconds = new AtomicLong(125);
        var limiter = new AuthRateLimiter(seconds::get);
        for (int attempt = 0; attempt < 10; attempt++) {
            limiter.acquire("source-" + attempt, "same@example.org");
        }
        var limited = assertThrows(RateLimitException.class,
                () -> limiter.acquire("another-source", "same@example.org"));
        assertThat(limited.retryAfterSeconds()).isEqualTo(55);
        limiter.acquire("another-source", "other@example.org");
        seconds.set(180);
        limiter.acquire("another-source", "same@example.org");
    }

    @Test
    void throttlesOneSourceAcrossAccounts() {
        var limiter = new AuthRateLimiter(() -> 125);
        for (int attempt = 0; attempt < 30; attempt++) {
            limiter.acquire("same-source", attempt + "@example.org");
        }
        assertThrows(RateLimitException.class, () -> limiter.acquire("same-source", "other@example.org"));
        limiter.acquire("another-source", "other@example.org");
    }
}
