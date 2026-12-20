package com.example.booking.venue.dto;

import com.example.booking.venue.entity.VenueOpeningHours;

import java.time.LocalTime;

public record OpeningHoursResponse(
        short dayOfWeek,
        LocalTime openTime,
        LocalTime closeTime
) {
    public static OpeningHoursResponse from(VenueOpeningHours entity) {
        return new OpeningHoursResponse(
                entity.getDayOfWeek(),
                entity.getOpenTime(),
                entity.getCloseTime()
        );
    }
}
