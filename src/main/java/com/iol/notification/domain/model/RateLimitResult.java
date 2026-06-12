package com.iol.notification.domain.model;

/**
 * The outcome of a rate limit check.
 *
 * Always non-null — the algorithm never returns null, and {@link #failOpen()} covers
 * store failures. Callers do not need defensive null checks.
 *
 * All fields needed to write HTTP 429 response headers are included here so the filter
 * does not need to know about limits or windows.
 */
public record RateLimitResult(
        boolean allowed,
        long limit,
        long remaining,        // 0 when blocked; never negative
        long resetEpoch,       // Unix epoch second when the current window resets
        long retryAfterSeconds // seconds until the client may retry
) {

    /**
     * Fail-open result: used when the counter store throws an unexpected exception.
     * Allows the request through so a rate limiter failure does not bring down the service.
     */
    public static RateLimitResult failOpen() {
        return new RateLimitResult(true, 0, 0, 0, 0);
    }
}
