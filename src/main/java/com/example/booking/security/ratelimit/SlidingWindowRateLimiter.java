package com.example.booking.security.ratelimit;

import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Bộ giới hạn tần suất theo cửa sổ trượt (Sliding Window Log) an toàn đa luồng (thread-safe)
 * với cơ chế giới hạn số khóa lưu trong bộ nhớ để chống tấn công cạn kiệt RAM.
 */
@Service
public class SlidingWindowRateLimiter {

    public record RateLimitDecision(
            boolean allowed,
            int limit,
            int remaining,
            long retryAfterSeconds
    ) {
    }

    private final RateLimitProperties properties;
    private final Clock clock;
    private final ConcurrentHashMap<String, Deque<Long>> buckets = new ConcurrentHashMap<>();

    public SlidingWindowRateLimiter(RateLimitProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
    }

    public RateLimitDecision tryAcquire(RateLimitBucket bucket, String clientKey) {
        int maxRequests = resolveMaxRequests(bucket);
        long windowMs = resolveWindowSeconds(bucket) * 1000L;
        long nowMs = clock.millis();
        long windowStartMs = nowMs - windowMs;

        String compositeKey = bucket.name() + ":" + (clientKey == null || clientKey.isBlank() ? "unknown" : clientKey);

        if (buckets.size() >= properties.maxTrackedKeys() && !buckets.containsKey(compositeKey)) {
            evictExpiredBuckets(nowMs);
        }

        Deque<Long> timestamps = buckets.computeIfAbsent(compositeKey, k -> new ArrayDeque<>());
        synchronized (timestamps) {
            while (!timestamps.isEmpty() && timestamps.peekFirst() <= windowStartMs) {
                timestamps.pollFirst();
            }

            if (timestamps.size() >= maxRequests) {
                long oldestMs = timestamps.peekFirst();
                long retryAfterMs = Math.max(1000L, (oldestMs + windowMs) - nowMs);
                long retryAfterSeconds = (retryAfterMs + 999L) / 1000L;
                return new RateLimitDecision(false, maxRequests, 0, retryAfterSeconds);
            }

            timestamps.addLast(nowMs);
            int remaining = Math.max(0, maxRequests - timestamps.size());
            return new RateLimitDecision(true, maxRequests, remaining, 0L);
        }
    }

    public void clear() {
        buckets.clear();
    }

    public int trackedKeyCount() {
        return buckets.size();
    }

    private void evictExpiredBuckets(long nowMs) {
        long maxWindowMs = Math.max(
                Math.max(properties.authWindowSeconds(), properties.otpWindowSeconds()),
                Math.max(properties.holdWindowSeconds(), properties.publicApiWindowSeconds())
        ) * 1000L;
        long cutoff = nowMs - maxWindowMs;

        Iterator<Map.Entry<String, Deque<Long>>> it = buckets.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, Deque<Long>> entry = it.next();
            Deque<Long> deque = entry.getValue();
            synchronized (deque) {
                if (deque.isEmpty() || deque.peekLast() <= cutoff) {
                    it.remove();
                }
            }
        }
        // Hard safety cap if all entries are still active under an IP-spraying flood
        if (buckets.size() >= properties.maxTrackedKeys()) {
            int toDrop = Math.max(1, properties.maxTrackedKeys() / 10);
            Iterator<String> keyIt = buckets.keySet().iterator();
            while (keyIt.hasNext() && toDrop-- > 0) {
                keyIt.next();
                keyIt.remove();
            }
        }
    }

    private int resolveMaxRequests(RateLimitBucket bucket) {
        return switch (bucket) {
            case OTP -> properties.otpMaxRequests();
            case AUTH -> properties.authMaxRequests();
            case BOOKING_HOLD -> properties.holdMaxRequests();
            case PUBLIC_GENERAL -> properties.publicApiMaxRequests();
        };
    }

    private int resolveWindowSeconds(RateLimitBucket bucket) {
        return switch (bucket) {
            case OTP -> properties.otpWindowSeconds();
            case AUTH -> properties.authWindowSeconds();
            case BOOKING_HOLD -> properties.holdWindowSeconds();
            case PUBLIC_GENERAL -> properties.publicApiWindowSeconds();
        };
    }
}
