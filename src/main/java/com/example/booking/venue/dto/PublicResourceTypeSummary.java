package com.example.booking.venue.dto;

import com.example.booking.resource.entity.enums.ResourceCategory;

import java.util.UUID;

public record PublicResourceTypeSummary(
        UUID id,
        String code,
        String name,
        ResourceCategory category,
        String icon,
        short slotMinutes,
        int resourceCount,
        PublicBookingPolicySummary policy
) {
}
