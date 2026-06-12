package com.iol.notification.domain.port;

import com.iol.notification.domain.model.RateLimitKey;
import com.iol.notification.domain.model.RateLimitResult;

/**
 * In-port: check and record a request against the rate limit for the given key.
 *
 * Contract:
 * - Never returns null.
 * - Never throws a checked exception.
 * - If the backing store is unavailable, returns a fail-open result (allowed=true).
 */
public interface RateLimiterUseCase {

    /**
     * @param key identifies the tenant/project/path bucket to check
     * @return    the rate limit decision, including data for HTTP 429 response headers
     */
    RateLimitResult check(RateLimitKey key);
}
