package com.example.booking.admin.dto;

import com.example.booking.resource.entity.ResourceType;
import com.example.booking.resource.entity.enums.ResourceCategory;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record AdminResourceTypeResponse(
        UUID id,
        String code,
        String name,
        ResourceCategory category,
        String icon,
        short slotMinutes,
        List<Map<String, Object>> attributeSchema,
        List<Map<String, Object>> filterSchema,
        String policyKey,
        int sortOrder,
        boolean active,
        long usageCount,
        Instant createdAt,
        Instant updatedAt
) {
    public static AdminResourceTypeResponse from(ResourceType rt, long usageCount) {
        return new AdminResourceTypeResponse(
                rt.getId(),
                rt.getCode(),
                rt.getName(),
                rt.getCategory(),
                rt.getIcon(),
                rt.getSlotMinutes(),
                rt.getAttributeSchema() == null ? List.of() : rt.getAttributeSchema(),
                rt.getFilterSchema() == null ? List.of() : rt.getFilterSchema(),
                rt.getPolicyKey(),
                rt.getSortOrder(),
                rt.isActive(),
                usageCount,
                rt.getCreatedAt(),
                rt.getUpdatedAt()
        );
    }
}
