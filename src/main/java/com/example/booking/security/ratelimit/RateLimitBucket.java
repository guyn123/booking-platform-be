package com.example.booking.security.ratelimit;

/**
 * Phân nhóm chính sách giới hạn tần suất theo mức độ nhạy cảm của endpoint.
 */
public enum RateLimitBucket {
    OTP,
    AUTH,
    BOOKING_HOLD,
    PUBLIC_GENERAL
}
