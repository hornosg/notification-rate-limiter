package com.iol.notification.infrastructure.store;

import com.iol.ratelimiter.infrastructure.store.SimpleInMemoryRateLimitStore;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Spring-managed extension of {@link SimpleInMemoryRateLimitStore}.
 *
 * Adds scheduled eviction of expired window entries so memory does not grow
 * indefinitely. The base class handles all thread-safe read/write logic.
 *
 * <h2>Why two windows are retained</h2>
 * The sliding window algorithm always reads the previous window's count.
 * Evicting anything older than 2 × the minimum window size (60s) is therefore safe.
 */
@Component
public class InMemoryRateLimitStore extends SimpleInMemoryRateLimitStore {

    /**
     * Removes window entries that are too old to be needed by the algorithm.
     * Runs every 60s. The 120s cutoff retains two windows (current + previous).
     */
    @Scheduled(fixedDelay = 60_000)
    void evictExpiredWindows() {
        long cutoff = Instant.now().getEpochSecond() - 120; // 2 × minimum window (60s)
        counters.forEach((key, windows) ->
                windows.keySet().removeIf(windowStart -> windowStart < cutoff));
    }
}
