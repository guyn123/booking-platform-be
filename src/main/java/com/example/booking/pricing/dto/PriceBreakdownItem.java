package com.example.booking.pricing.dto;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

/**
 * Một đoạn khung giờ trong chi tiết tách giá {@code price_breakdown}.
 */
public record PriceBreakdownItem(
        UUID ruleId,
        String ruleName,
        LocalDate date,
        LocalTime startTime,
        LocalTime endTime,
        long durationMinutes,
        long pricePerHour,
        long amount
) {
}
