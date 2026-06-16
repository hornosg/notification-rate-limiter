package com.iol.ratelimiter.domain.port;

import com.iol.ratelimiter.domain.model.RateLimitKey;
import com.iol.ratelimiter.domain.model.RateLimitResult;

/**
 * Extension point for observability: receives rate limiter events.
 *
 * Implement to capture metrics, audit logs, or telemetry without coupling the
 * core algorithm to any specific framework (Micrometer, OpenTelemetry, etc.).
 *
 * All methods have empty default implementations so implementing classes
 * only override what they need.
 *
 * <h2>Example implementations</h2>
 * <ul>
 *   <li>Micrometer counter per key/decision</li>
 *   <li>Structured audit log (JSON)</li>
 *   <li>OpenTelemetry span attributes</li>
 * </ul>
 */
public interface RateLimiterObserver {

    /** Called when a request is allowed through. */
    default void onRequestAllowed(RateLimitKey key, RateLimitResult result) {}

    /** Called when a request is blocked (429). */
    default void onRequestBlocked(RateLimitKey key, RateLimitResult result) {}

    /** Called when the backing store throws an unexpected exception (fail-open path). */
    default void onError(RateLimitKey key, Exception error) {}
}
