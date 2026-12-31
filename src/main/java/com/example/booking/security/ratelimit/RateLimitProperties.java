package com.example.booking.security.ratelimit;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Cấu hình giới hạn tần suất (rate limiting) cho các nhóm endpoint nhạy cảm.
 */
@ConfigurationProperties(prefix = "app.rate-limit")
public record RateLimitProperties(
        boolean enabled,
        int authMaxRequests,
        int authWindowSeconds,
        int otpMaxRequests,
        int otpWindowSeconds,
        int holdMaxRequests,
        int holdWindowSeconds,
        int publicApiMaxRequests,
        int publicApiWindowSeconds,
        int maxTrackedKeys
) {
    public RateLimitProperties {
        if (authMaxRequests <= 0) authMaxRequests = 20;
        if (authWindowSeconds <= 0) authWindowSeconds = 900;
        if (otpMaxRequests <= 0) otpMaxRequests = 5;
        if (otpWindowSeconds <= 0) otpWindowSeconds = 300;
        if (holdMaxRequests <= 0) holdMaxRequests = 15;
        if (holdWindowSeconds <= 0) holdWindowSeconds = 60;
        if (publicApiMaxRequests <= 0) publicApiMaxRequests = 120;
        if (publicApiWindowSeconds <= 0) publicApiWindowSeconds = 60;
        if (maxTrackedKeys <= 0) maxTrackedKeys = 10_000;
    }

    public static RateLimitProperties defaults(boolean enabled) {
        return new RateLimitProperties(enabled, 20, 900, 5, 300, 15, 60, 120, 60, 10_000);
    }
}
