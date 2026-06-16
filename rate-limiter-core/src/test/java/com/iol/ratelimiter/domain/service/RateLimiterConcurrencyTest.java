package com.iol.ratelimiter.domain.service;

import com.iol.ratelimiter.domain.model.RateLimitKey;
import com.iol.ratelimiter.domain.model.RateLimitResult;
import com.iol.ratelimiter.domain.model.RateLimitRule;
import com.iol.ratelimiter.infrastructure.store.SimpleInMemoryRateLimitStore;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that the sliding window counter is thread-safe under concurrent load.
 *
 * The AtomicLong CAS approach admits at most ~1 extra request through at a window
 * boundary due to the non-atomic read+increment pair. This test asserts the
 * practical tolerance: allowedCount ∈ [limit, limit + 1].
 */
class RateLimiterConcurrencyTest {

    private static final int THREADS = 20;
    private static final long LIMIT  = 10;

    @Test
    void atMostLimitPlusOneConcurrentRequestsAreAllowed() throws InterruptedException {
        RateLimitKey key = new RateLimitKey("acme", "project-a", "/api/v1/notifications");

        // Fixed clock: all threads share the same window (no boundary effects)
        Clock clock = Clock.fixed(Instant.ofEpochSecond(3630L), ZoneOffset.UTC); // 30 s into window 3600
        RateLimitRule rule = new RateLimitRule("acme", "project-a", "/api/v1/notifications", LIMIT, 60);
        SimpleInMemoryRateLimitStore store = new SimpleInMemoryRateLimitStore();
        SlidingWindowRateLimiter limiter = new SlidingWindowRateLimiter(store, List.of(rule), clock);

        CountDownLatch startGate  = new CountDownLatch(1); // all threads wait here
        CountDownLatch doneSignal = new CountDownLatch(THREADS);
        AtomicInteger  allowed    = new AtomicInteger(0);

        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        for (int i = 0; i < THREADS; i++) {
            pool.submit(() -> {
                try {
                    startGate.await(); // wait for the gun
                    RateLimitResult result = limiter.check(key);
                    if (result.allowed()) allowed.incrementAndGet();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    doneSignal.countDown();
                }
            });
        }

        startGate.countDown();  // fire: all 20 threads hit the limiter simultaneously
        doneSignal.await();
        pool.shutdown();

        // The sliding window counter is not perfectly atomic at increment time.
        // We allow exactly 1 extra request to pass due to read/CAS non-atomicity (ADR-003).
        assertThat(allowed.get())
                .as("allowed requests should be within [limit, limit+1]")
                .isGreaterThanOrEqualTo((int) LIMIT)
                .isLessThanOrEqualTo((int) LIMIT + 1);
    }
}
