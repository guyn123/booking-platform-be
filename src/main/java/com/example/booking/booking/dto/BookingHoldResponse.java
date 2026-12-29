package com.example.booking.booking.dto;

import com.example.booking.booking.entity.enums.BookingStatus;
import com.example.booking.pricing.dto.PriceBreakdownItem;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

public record BookingHoldResponse(
        UUID id,
        String code,
        BookingStatus status,
        UUID venueId,
        String venueSlug,
        String venueName,
        UUID resourceId,
        String resourceName,
        String resourceTypeName,
        LocalDate date,
        LocalTime startTime,
        LocalTime endTime,
        Instant startAt,
        Instant endAt,
        long durationMinutes,
        long priceTotal,
        long depositRequired,
        short depositPercent,
        List<PriceBreakdownItem> priceBreakdown,
        short holdMinutes,
        Instant holdExpiresAt,
        String holdToken,
        boolean requireLogin,
        int freeCancelHours
) {
}
