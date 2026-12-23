package com.example.booking.venue.dto;

import com.example.booking.resource.entity.enums.ResourceCategory;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public record ResourceAvailabilityResponse(
        UUID resourceId,
        UUID resourceTypeId,
        String resourceTypeCode,
        String resourceTypeName,
        ResourceCategory category,
        String name,
        String description,
        Integer capacity,
        Map<String, Object> attributes,
        short slotMinutes,
        PublicBookingPolicySummary policy,
        List<AvailabilitySlotResponse> slots
) {
}
