package com.example.booking.resource.dto;

import com.example.booking.resource.entity.ResourceType;
import com.example.booking.resource.entity.enums.ResourceCategory;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record ResourceTypeResponse(
        UUID id,
        UUID tenantId,
        boolean system,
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
        Instant createdAt,
        Instant updatedAt
) {
    public static ResourceTypeResponse from(ResourceType entity) {
        return new ResourceTypeResponse(
                entity.getId(),
                entity.getTenantId(),
                entity.getTenantId() == null,
                entity.getCode(),
                entity.getName(),
                entity.getCategory(),
                entity.getIcon(),
                entity.getSlotMinutes(),
                entity.getAttributeSchema() == null ? List.of() : entity.getAttributeSchema(),
                entity.getFilterSchema() == null ? List.of() : entity.getFilterSchema(),
                entity.getPolicyKey(),
                entity.getSortOrder(),
                entity.isActive(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }
}
