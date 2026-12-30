package com.example.booking.discovery.dto;

import com.example.booking.resource.entity.enums.ResourceCategory;

import java.util.List;
import java.util.UUID;

public record PublicSearchResourceTypeOption(
        UUID id,
        String code,
        String name,
        ResourceCategory category,
        String icon,
        short slotMinutes,
        int venueCount,
        List<PublicDynamicFilterField> filters
) {
}
