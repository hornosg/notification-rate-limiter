package com.iol.ratelimiter.infrastructure.store;

import com.iol.ratelimiter.domain.port.RateLimitStore;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Framework-agnostic in-memory implementation of {@link RateLimitStore}.
 *
 * Uses a nested {@link ConcurrentHashMap} structure:
 * <pre>
 *   counters: Map&lt; rateLimitKey → Map&lt; windowStart → AtomicLong &gt; &gt;
 * </pre>
 *
 * Thread-safe via {@link ConcurrentHashMap} + {@link AtomicLong#incrementAndGet()}.
 * No eviction logic — extend to add lifecycle management (e.g., scheduled cleanup).
 *
 * @see com.iol.notification.infrastructure.store.InMemoryRateLimitStore
 */
public class SimpleInMemoryRateLimitStore implements RateLimitStore {

    protected final ConcurrentHashMap<String, ConcurrentHashMap<Long, AtomicLong>> counters =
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
}
