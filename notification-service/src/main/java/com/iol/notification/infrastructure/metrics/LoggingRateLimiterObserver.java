package com.iol.notification.infrastructure.metrics;

import com.iol.ratelimiter.domain.model.RateLimitKey;
import com.iol.ratelimiter.domain.model.RateLimitResult;
import com.iol.ratelimiter.domain.port.RateLimiterObserver;
import org.springframework.stereotype.Component;

import java.util.logging.Logger;

/**
 * Logs rate limit decisions using java.util.logging.
 *
 * Swap or extend with Micrometer counters, OpenTelemetry spans, or structured JSON
 * by adding another {@link RateLimiterObserver} bean — no changes to the core needed.
 *
 * Log levels:
 * - FINE:    allowed requests (high volume; disabled in prod by default)
 * - WARNING: blocked requests
 * - SEVERE:  store errors (fail-open path)
 */
@Component
public class LoggingRateLimiterObserver implements RateLimiterObserver {

    private static final Logger log = Logger.getLogger(LoggingRateLimiterObserver.class.getName());

    @Override
    public void onRequestAllowed(RateLimitKey key, RateLimitResult result) {
        log.fine(() -> "ALLOWED key=" + key.asString() + " remaining=" + result.remaining());
    }

    @Override
    public void onRequestBlocked(RateLimitKey key, RateLimitResult result) {
        log.warning(() -> "BLOCKED key=" + key.asString()
                + " retryAfter=" + result.retryAfterSeconds() + "s");
    }

    @Override
    public void onError(RateLimitKey key, Exception error) {
        log.severe(() -> "ERROR key=" + key.asString() + " error=" + error.getMessage());
    }
}
