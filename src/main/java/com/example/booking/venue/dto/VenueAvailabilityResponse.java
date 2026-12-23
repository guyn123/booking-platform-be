package com.example.booking.venue.dto;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

public record VenueAvailabilityResponse(
        UUID venueId,
        String slug,
        String venueName,
        String timezone,
        LocalDate date,
        short dayOfWeek,
        boolean open,
        LocalTime openTime,
        LocalTime closeTime,
        List<ResourceAvailabilityResponse> resources
) {
}
