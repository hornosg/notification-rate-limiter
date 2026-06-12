package com.iol.notification.domain.port;

/**
 * Out-port: counter storage for the sliding window rate limiter.
 *
 * Two separate operations are provided because the sliding window algorithm
 * needs to read the previous window count (read-only) and increment the current
 * window count (write) — collapsing them into one would leak algorithm knowledge
 * into this interface.
 *
 * Implementations must be thread-safe.
 */
public interface RateLimitStore {

    /**
     * Atomically increments the counter for (key, windowStart) and returns the new value.
     *
     * @param key         rate limit key string (from {@code RateLimitKey.asString()})
     * @param windowStart Unix epoch second of the window's start
     * @return            new counter value after increment
     */
    long incrementAndGet(String key, long windowStart);

    /**
     * Returns the current counter value for (key, windowStart) without modifying it.
     * Returns 0 if no counter exists for the given key and window.
     *
     * @param key         rate limit key string
     * @param windowStart Unix epoch second of the window's start
     * @return            current counter value, or 0 if absent
     */
    long get(String key, long windowStart);
}
