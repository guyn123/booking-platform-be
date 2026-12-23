package com.example.booking.venue.dto;

import java.time.Instant;
import java.time.LocalTime;

public record AvailabilitySlotResponse(
        LocalTime startTime,
        LocalTime endTime,
        Instant startAt,
        Instant endAt,
        int durationMinutes,
        AvailabilitySlotStatus status,
        boolean bookable,
        Long price,
        Long depositRequired,
        String pricingLabel
) {
}
