package com.example.booking.discovery.dto;

import com.example.booking.resource.entity.enums.ResourceCategory;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Map;
import java.util.UUID;

public record PublicVenueSearchQuery(
        String q,
        String city,
        String district,
        ResourceCategory category,
        String resourceTypeCode,
        UUID resourceTypeId,
        LocalDate date,
        LocalTime startTime,
        LocalTime endTime,
        boolean onlyAvailable,
        Integer minCapacity,
        Map<String, String> dynamicFilters,
        String sort,
        int page,
        int size
) {
}
