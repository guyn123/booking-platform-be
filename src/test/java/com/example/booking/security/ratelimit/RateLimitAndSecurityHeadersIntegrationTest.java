package com.example.booking.security.ratelimit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "app.rate-limit.enabled=true",
        "app.rate-limit.auth-max-requests=3",
        "app.rate-limit.auth-window-seconds=60",
        "app.rate-limit.otp-max-requests=2",
        "app.rate-limit.otp-window-seconds=60",
        "app.rate-limit.hold-max-requests=2",
        "app.rate-limit.hold-window-seconds=60",
        "app.rate-limit.public-api-max-requests=50",
        "app.rate-limit.public-api-window-seconds=60"
})
class RateLimitAndSecurityHeadersIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private SlidingWindowRateLimiter rateLimiter;

    @BeforeEach
    void setUp() {
        rateLimiter.clear();
    }

    @Test
    void apiResponses_includeStandardSecurityHeaders() throws Exception {
        mockMvc.perform(get("/api/v1/health"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("Referrer-Policy", "strict-origin-when-cross-origin"))
                .andExpect(header().string("Permissions-Policy", "camera=(), microphone=(), geolocation=()"));
    }

    @Test
    void authLogin_throttlesExcessAttemptsPerIpWith429AndRetryAfter() throws Exception {
        String body = "{\"email\":\"nobody@rate-test.vn\",\"password\":\"WrongPass123!\"}";

        for (int i = 0; i < 3; i++) {
            mockMvc.perform(post("/api/v1/auth/login")
                            .with(req -> {
                                req.setRemoteAddr("10.20.30.1");
                                return req;
                            })
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isUnauthorized())
                    .andExpect(header().string(RateLimitingFilter.HEADER_LIMIT, "3"))
                    .andExpect(header().string(RateLimitingFilter.HEADER_REMAINING, String.valueOf(2 - i)));
        }

        // 4th attempt from same IP -> 429 TOO_MANY_REQUESTS
        mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> {
                            req.setRemoteAddr("10.20.30.1");
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(RateLimitingFilter.HEADER_RETRY_AFTER))
                .andExpect(jsonPath("$.code").value("TOO_MANY_REQUESTS"));

        // Different IP is unaffected
        mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> {
                            req.setRemoteAddr("10.20.30.2");
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(RateLimitingFilter.HEADER_REMAINING, "2"));
    }

    @Test
    void bookingHoldAndOtp_applyStricterDedicatedRateLimitBuckets() throws Exception {
        // BOOKING_HOLD limit is 2/min
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/api/v1/public/bookings/hold")
                            .with(req -> {
                                req.setRemoteAddr("10.20.40.1");
                                return req;
                            })
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(header().string(RateLimitingFilter.HEADER_LIMIT, "2"));
        }

        mockMvc.perform(post("/api/v1/public/bookings/hold")
                        .with(req -> {
                            req.setRemoteAddr("10.20.40.1");
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("TOO_MANY_REQUESTS"));

        // OTP limit is 2/min (forgot-password)
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/api/v1/auth/forgot-password")
                            .with(req -> {
                                req.setRemoteAddr("10.20.40.9");
                                return req;
                            })
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"ghost@rate-test.vn\"}"))
                    .andExpect(status().isOk())
                    .andExpect(header().string(RateLimitingFilter.HEADER_LIMIT, "2"));
        }

        mockMvc.perform(post("/api/v1/auth/forgot-password")
                        .with(req -> {
                            req.setRemoteAddr("10.20.40.9");
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"ghost@rate-test.vn\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("TOO_MANY_REQUESTS"));
    }

    @Test
    void paymentWebhooks_bypassRateLimiting() throws Exception {
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/api/v1/public/payments/payos/webhook")
                            .with(req -> {
                                req.setRemoteAddr("10.20.50.1");
                                return req;
                            })
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{}"))
                    .andExpect(header().doesNotExist(RateLimitingFilter.HEADER_LIMIT));
        }
    }
}
