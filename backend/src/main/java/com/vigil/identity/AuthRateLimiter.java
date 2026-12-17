package com.vigil.identity;

import com.vigil.api.error.RateLimitException;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.function.LongSupplier;
import org.springframework.stereotype.Component;

@Component
public class AuthRateLimiter {
    private static final int WINDOW_SECONDS = 60;
    private static final int MAX_ACCOUNTS = 10_000;
    private static final int MAX_SOURCES = 10_000;
    private final Map<String, Integer> sources = new HashMap<>();
    private final Map<String, Integer> accounts = new HashMap<>();
    private final LongSupplier seconds;
    private long window = Long.MIN_VALUE;

    public AuthRateLimiter() {
        this(() -> Instant.now().getEpochSecond());
    }

    AuthRateLimiter(LongSupplier seconds) {
        this.seconds = seconds;
    }

    public synchronized void acquire(String source, String email) {
        long now = seconds.getAsLong();
        long current = Math.floorDiv(now, WINDOW_SECONDS);
        if (window != current) {
            sources.clear();
            accounts.clear();
            window = current;
        }
        int sourceCount = sources.getOrDefault(source, 0);
        int accountCount = accounts.getOrDefault(email, 0);
        if (sourceCount >= 30 || accountCount >= 10
                || (sourceCount == 0 && sources.size() >= MAX_SOURCES)
                || (accountCount == 0 && accounts.size() >= MAX_ACCOUNTS)) {
            throw new RateLimitException(WINDOW_SECONDS - (int) Math.floorMod(now, WINDOW_SECONDS));
        }
        sources.put(source, sourceCount + 1);
        accounts.put(email, accountCount + 1);
    }
}
