package com.example.booking.security.ratelimit;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class SlidingWindowRateLimiterTest {

    private static class MutableClock extends Clock {
        private final AtomicReference<Instant> current;

        MutableClock(Instant initial) {
            this.current = new AtomicReference<>(initial);
        }

        void advanceSeconds(long seconds) {
            current.updateAndGet(i -> i.plusSeconds(seconds));
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current.get();
        }
    }

    @Test
    void tryAcquire_enforcesWindowLimitAndResetsAfterSlidingWindowExpires() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-31T10:00:00Z"));
        RateLimitProperties props = new RateLimitProperties(true, 3, 60, 2, 30, 5, 60, 10, 60, 100);
        SlidingWindowRateLimiter limiter = new SlidingWindowRateLimiter(props, clock);

        assertThat(limiter.tryAcquire(RateLimitBucket.AUTH, "10.0.0.1"))
                .satisfies(d -> {
                    assertThat(d.allowed()).isTrue();
                    assertThat(d.limit()).isEqualTo(3);
                    assertThat(d.remaining()).isEqualTo(2);
                });
        clock.advanceSeconds(10);
        assertThat(limiter.tryAcquire(RateLimitBucket.AUTH, "10.0.0.1").remaining()).isEqualTo(1);
        clock.advanceSeconds(10);
        assertThat(limiter.tryAcquire(RateLimitBucket.AUTH, "10.0.0.1").remaining()).isEqualTo(0);

        // 4th attempt within 60s window is blocked
        SlidingWindowRateLimiter.RateLimitDecision blocked = limiter.tryAcquire(RateLimitBucket.AUTH, "10.0.0.1");
        assertThat(blocked.allowed()).isFalse();
        assertThat(blocked.remaining()).isEqualTo(0);
        assertThat(blocked.retryAfterSeconds()).isBetween(39L, 41L);

        // Another IP is completely isolated
        assertThat(limiter.tryAcquire(RateLimitBucket.AUTH, "10.0.0.2").allowed()).isTrue();

        // Another bucket for same IP is isolated
        assertThat(limiter.tryAcquire(RateLimitBucket.BOOKING_HOLD, "10.0.0.1").allowed()).isTrue();

        // Advance past the first request's 60s window -> 1 slot opens
        clock.advanceSeconds(41);
        assertThat(limiter.tryAcquire(RateLimitBucket.AUTH, "10.0.0.1").allowed()).isTrue();
    }

    @Test
    void tryAcquire_isThreadSafeUnderConcurrentBurst() throws Exception {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-31T10:00:00Z"));
        RateLimitProperties props = new RateLimitProperties(true, 5, 60, 5, 60, 5, 60, 5, 60, 500);
        SlidingWindowRateLimiter limiter = new SlidingWindowRateLimiter(props, clock);

        int threads = 20;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger allowed = new AtomicInteger();
        AtomicInteger rejected = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                try {
                    start.await(5, TimeUnit.SECONDS);
                    if (limiter.tryAcquire(RateLimitBucket.BOOKING_HOLD, "203.0.113.10").allowed()) {
                        allowed.incrementAndGet();
                    } else {
                        rejected.incrementAndGet();
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }));
        }

        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        start.countDown();
        for (Future<?> f : futures) {
            f.get(10, TimeUnit.SECONDS);
        }
        pool.shutdownNow();

        assertThat(allowed.get()).isEqualTo(5);
        assertThat(rejected.get()).isEqualTo(15);
    }

    @Test
    void tryAcquire_boundsTrackedKeyCountUnderIpSpray() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-31T10:00:00Z"));
        RateLimitProperties props = new RateLimitProperties(true, 10, 60, 5, 60, 5, 60, 10, 60, 20);
        SlidingWindowRateLimiter limiter = new SlidingWindowRateLimiter(props, clock);

        for (int i = 0; i < 60; i++) {
            limiter.tryAcquire(RateLimitBucket.PUBLIC_GENERAL, "198.51.100." + i);
        }

        assertThat(limiter.trackedKeyCount()).isLessThanOrEqualTo(20);
    }
}
