package com.example.booking.venue.dto;

import com.example.booking.media.dto.VenueImageResponse;
import com.example.booking.resource.entity.enums.ResourceCategory;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public record PublicResourceResponse(
        UUID id,
        UUID resourceTypeId,
        String resourceTypeCode,
        String resourceTypeName,
        ResourceCategory category,
        short slotMinutes,
        String name,
        String description,
        Integer capacity,
        Map<String, Object> attributes,
        int sortOrder,
        Long minPricePerHour,
        Long maxPricePerHour,
        List<VenueImageResponse> images
) {
}
