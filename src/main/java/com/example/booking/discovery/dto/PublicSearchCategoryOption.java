package com.example.booking.discovery.dto;

import com.example.booking.resource.entity.enums.ResourceCategory;

public record PublicSearchCategoryOption(
        ResourceCategory code,
        String label
) {
}
