package com.example.booking.security.ratelimit;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;

/**
 * Filter áp dụng giới hạn tần suất (rate-limit) theo IP cho các endpoint nhạy cảm:
 * - Gửi OTP đặt chỗ / quên mật khẩu ({@code OTP})
 * - Đăng nhập, đăng ký, đặt lại mật khẩu, refresh token ({@code AUTH})
 * - Giữ chỗ đặt sân công khai ({@code BOOKING_HOLD})
 * - API tra cứu công khai ({@code PUBLIC_GENERAL}, loại trừ webhook cổng thanh toán)
 */
@Slf4j
@RequiredArgsConstructor
public class RateLimitingFilter extends OncePerRequestFilter {

    public static final String HEADER_LIMIT = "X-RateLimit-Limit";
    public static final String HEADER_REMAINING = "X-RateLimit-Remaining";
    public static final String HEADER_RETRY_AFTER = "Retry-After";

    private final RateLimitProperties properties;
    private final SlidingWindowRateLimiter rateLimiter;

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        if (!properties.enabled() || HttpMethod.OPTIONS.matches(request.getMethod())) {
            filterChain.doFilter(request, response);
            return;
        }

        RateLimitBucket bucket = resolveBucket(request);
        if (bucket == null) {
            filterChain.doFilter(request, response);
            return;
        }

        String clientIp = resolveClientKey(request);
        SlidingWindowRateLimiter.RateLimitDecision decision = rateLimiter.tryAcquire(bucket, clientIp);

        response.setHeader(HEADER_LIMIT, String.valueOf(decision.limit()));
        response.setHeader(HEADER_REMAINING, String.valueOf(decision.remaining()));

        if (!decision.allowed()) {
            response.setHeader(HEADER_RETRY_AFTER, String.valueOf(decision.retryAfterSeconds()));
            log.warn("Rate limit exceeded: bucket={}, ip={}, method={}, path={}",
                    bucket, clientIp, request.getMethod(), request.getRequestURI());
            writeRateLimitExceededJson(response, decision.retryAfterSeconds());
            return;
        }

        filterChain.doFilter(request, response);
    }

    static RateLimitBucket resolveBucket(HttpServletRequest request) {
        String path = request.getRequestURI();
        String method = request.getMethod();
        if (path == null) {
            return null;
        }

        // Never rate-limit payment provider webhooks/IPNs
        if (path.startsWith("/api/v1/public/payments/payos/webhook")
                || path.startsWith("/api/v1/public/payments/vnpay/ipn")) {
            return null;
        }

        if (HttpMethod.POST.matches(method)) {
            if ((path.startsWith("/api/v1/public/bookings/") && path.endsWith("/otp"))
                    || "/api/v1/auth/forgot-password".equals(path)
                    || "/api/v1/auth/resend-verification-otp".equals(path)) {
                return RateLimitBucket.OTP;
            }
            if ("/api/v1/public/bookings/hold".equals(path)) {
                return RateLimitBucket.BOOKING_HOLD;
            }
            if (path.startsWith("/api/v1/auth/") && !"/api/v1/auth/logout".equals(path)) {
                return RateLimitBucket.AUTH;
            }
        }

        if (path.startsWith("/api/v1/public/")) {
            return RateLimitBucket.PUBLIC_GENERAL;
        }
        return null;
    }

    private static String resolveClientKey(HttpServletRequest request) {
        String remoteAddr = request.getRemoteAddr();
        return (remoteAddr == null || remoteAddr.isBlank()) ? "unknown" : remoteAddr.trim();
    }

    private static void writeRateLimitExceededJson(
            HttpServletResponse response,
            long retryAfterSeconds
    ) throws IOException {
        response.setStatus(429);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        String message = String.format(
                "Bạn gửi yêu cầu quá nhanh. Vui lòng thử lại sau %d giây.",
                retryAfterSeconds
        );
        String body = String.format(
                "{\"success\":false,\"code\":\"TOO_MANY_REQUESTS\",\"message\":\"%s\",\"timestamp\":\"%s\"}",
                message, Instant.now()
        );
        response.getWriter().write(body);
    }
}
