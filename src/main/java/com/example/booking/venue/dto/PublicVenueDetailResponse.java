package com.example.booking.venue.dto;

import com.example.booking.media.dto.VenueImageResponse;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record PublicVenueDetailResponse(
        UUID id,
        String slug,
        String name,
        String description,
        String address,
        String ward,
        String district,
        String city,
        BigDecimal latitude,
        BigDecimal longitude,
        String phone,
        String contactEmail,
        String timezone,
        List<OpeningHoursResponse> openingHours,
        List<PublicResourceTypeSummary> resourceTypes,
        List<PublicResourceResponse> resources,
        List<VenueImageResponse> images,
        Long minPricePerHour,
        Long maxPricePerHour
) {
}
