package com.iol.ratelimiter.domain.service;

import com.iol.ratelimiter.domain.model.RateLimitKey;
import com.iol.ratelimiter.domain.model.RateLimitResult;
import com.iol.ratelimiter.domain.model.RateLimitRule;
import com.iol.ratelimiter.domain.port.RateLimitStore;
import com.iol.ratelimiter.domain.port.RateLimiterObserver;
import com.iol.ratelimiter.domain.port.RateLimiterUseCase;

import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import java.util.logging.Logger;

/**
 * Rate limiter implementation using the Sliding Window Counter algorithm.
 *
 * <h2>Algorithm</h2>
 * The sliding window counter is a hybrid between a fixed window counter and a sliding
 * window log. It keeps two counters per key (previous window + current window) and
 * estimates the request count in the rolling window via linear interpolation:
 *
 * <pre>
 *   estimate = count_prev_window × (1 - elapsed_fraction)
 *            + count_current_window
 * </pre>
 *
 * Where {@code elapsed_fraction = (now - currentWindowStart) / windowSize}.
 *
 * <h2>Why this algorithm</h2>
 * O(1) memory (2 longs per key), no edge-case spike at window boundaries, and the
 * approximation error is ~0.003% (per Cloudflare's published analysis).
 *
 * <h2>Concurrency</h2>
 * The increment is atomic via {@link java.util.concurrent.atomic.AtomicLong} CAS in the
 * store. The read of the previous window and the write to the current window are two
 * separate operations, which means under extreme contention at a window boundary
 * approximately 1 extra request may pass. This imprecision is accepted (same trade-off
 * Cloudflare documents for their implementation).
 *
 * <h2>No framework imports</h2>
 * This class is pure Java so it can be unit-tested with {@code Clock.fixed()} without
 * loading any framework context. The {@link Clock} is injected rather than calling
 * {@code Instant.now()} inline, which makes the time controllable in tests.
 *
 * <h2>Observability</h2>
 * {@link RateLimiterObserver} hooks are called on every decision. Inject implementations
 * to capture metrics, audit logs, or telemetry without coupling this class to any framework.
 */
public class SlidingWindowRateLimiter implements RateLimiterUseCase {

    private static final Logger log = Logger.getLogger(SlidingWindowRateLimiter.class.getName());

    /**
     * Hardcoded fallback rule applied when no configured rule matches the key.
     * Conservative by design — prevents unregistered tenants from hitting the service
     * without a limit.
     */
    private static final RateLimitRule DEFAULT_RULE =
            new RateLimitRule("*", "*", "/**", 1, 60);

    private final RateLimitStore store;
    private final List<RateLimitRule> rules;
    private final Clock clock;
    private final List<RateLimiterObserver> observers;

    public SlidingWindowRateLimiter(RateLimitStore store,
                                     List<RateLimitRule> rules,
                                     Clock clock,
                                     List<RateLimiterObserver> observers) {
        this.store     = store;
        this.rules     = rules;
        this.clock     = clock;
        this.observers = observers;
    }

    /** Convenience constructor with no observers. */
    public SlidingWindowRateLimiter(RateLimitStore store, List<RateLimitRule> rules, Clock clock) {
        this(store, rules, clock, List.of());
    }

    @Override
    public RateLimitResult check(RateLimitKey key) {
        try {
            return doCheck(key);
        } catch (Exception e) {
            // Fail-open: a bug or transient failure in the store must not bring down the service.
            // See ADR-004.
            log.severe("Rate limiter store error — failing open for key " + key.asString() + ": " + e.getMessage());
            observers.forEach(o -> o.onError(key, e));
            return RateLimitResult.failOpen();
        }
    }

    private RateLimitResult doCheck(RateLimitKey key) {
        RateLimitRule rule = resolveRule(key);
        long windowSeconds = rule.windowSeconds();

        long now = clock.instant().getEpochSecond();

        // Align window boundaries to epoch multiples of windowSeconds.
        // E.g. for windowSeconds=60: windows start at 0, 60, 120, ...
        long currentWindowStart = (now / windowSeconds) * windowSeconds;
        long prevWindowStart    = currentWindowStart - windowSeconds;

        long prevCount    = store.get(key.asString(), prevWindowStart);
        long currentCount = store.incrementAndGet(key.asString(), currentWindowStart);

        // How far into the current window are we? (0.0 = window just started, 1.0 = window about to end)
        double elapsedFraction = (double)(now - currentWindowStart) / windowSeconds;

        // The previous window contributes proportionally to how much of it falls inside the
        // rolling window [now - windowSeconds, now]. If we are 70% through the current window,
        // only 30% of previous window requests are within the rolling window → weight = 0.30.
        double estimate = prevCount * (1.0 - elapsedFraction) + currentCount;

        long resetEpoch = currentWindowStart + windowSeconds;
        long remaining  = Math.max(0L, rule.limit() - (long) estimate);
        boolean allowed = estimate <= rule.limit();

        RateLimitResult result = new RateLimitResult(allowed, rule.limit(), remaining, resetEpoch, resetEpoch - now);

        if (allowed) {
            observers.forEach(o -> o.onRequestAllowed(key, result));
        } else {
            observers.forEach(o -> o.onRequestBlocked(key, result));
        }

        return result;
    }

    /**
     * Finds the most specific rule that matches the key.
     * If no configured rule matches, returns the hardcoded default (1 req/60s).
     *
     * Specificity is determined by {@link RateLimitRule#specificity()}: exact tenant/project/path
     * beats wildcards. This mirrors how routing frameworks resolve overlapping patterns.
     */
    private RateLimitRule resolveRule(RateLimitKey key) {
        return rules.stream()
                .filter(rule -> rule.matches(key))
                .max(Comparator.comparingInt(RateLimitRule::specificity))
                .orElse(DEFAULT_RULE);
    }
}
