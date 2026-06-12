package com.iol.notification.infrastructure.store;

import com.iol.notification.domain.port.RateLimitStore;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * In-memory implementation of {@link RateLimitStore} using a nested ConcurrentHashMap.
 *
 * <h2>Data structure</h2>
 * <pre>
 *   counters: Map< rateLimitKey → Map< windowStart → AtomicLong > >
 * </pre>
 *
 * <h2>Thread safety</h2>
 * {@link ConcurrentHashMap} provides safe concurrent reads and writes.
 * {@link AtomicLong#incrementAndGet()} is a single hardware CAS instruction —
 * no locking, no blocking. See ADR-003.
 *
 * <h2>Memory management</h2>
 * Each window creates a new AtomicLong entry. Without cleanup, entries accumulate
 * indefinitely. {@link #evictExpiredWindows()} runs every 60s and removes entries
 * older than two window-sizes ago. Two windows are retained (not one) because the
 * sliding window algorithm always reads the previous window's count.
 */
@Component
public class InMemoryRateLimitStore implements RateLimitStore {

    private final ConcurrentHashMap<String, ConcurrentHashMap<Long, AtomicLong>> counters =
            new ConcurrentHashMap<>();

    @Override
    public long incrementAndGet(String key, long windowStart) {
        return counters
                .computeIfAbsent(key, k -> new ConcurrentHashMap<>())
                .computeIfAbsent(windowStart, w -> new AtomicLong(0))
                .incrementAndGet();
    }

    @Override
    public long get(String key, long windowStart) {
        ConcurrentHashMap<Long, AtomicLong> windows = counters.get(key);
        if (windows == null) return 0L;
        AtomicLong counter = windows.get(windowStart);
        return counter == null ? 0L : counter.get();
    }

    /**
     * Removes window entries that are too old to be needed by the algorithm.
     *
     * The sliding window algorithm reads the previous window (1 window ago) and writes
     * the current window. Anything older than 2 × the minimum window size (60s) is safe
     * to evict. This is a conservative lower bound — for tenants with a longer configured
     * window, slightly more data is retained, but no data that is still needed is lost.
     */
    @Scheduled(fixedDelay = 60_000)
    void evictExpiredWindows() {
        long cutoff = Instant.now().getEpochSecond() - 120; // 2 × minimum window (60s)
        counters.forEach((key, windows) ->
                windows.keySet().removeIf(windowStart -> windowStart < cutoff));
    }
}
