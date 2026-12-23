package com.example.booking.resource.dto;

import com.example.booking.resource.entity.Resource;
import com.example.booking.resource.entity.ResourceType;
import com.example.booking.resource.entity.enums.ResourceCategory;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record ResourceResponse(
        UUID id,
        UUID tenantId,
        UUID venueId,
        UUID resourceTypeId,
        String resourceTypeCode,
        String resourceTypeName,
        ResourceCategory resourceTypeCategory,
        Short slotMinutes,
        String name,
        String description,
        Integer capacity,
        Map<String, Object> attributes,
        boolean active,
        int sortOrder,
        long version,
        Instant createdAt,
        Instant updatedAt
) {
    public static ResourceResponse from(Resource resource, ResourceType type) {
        return new ResourceResponse(
                resource.getId(),
                resource.getTenantId(),
                resource.getVenueId(),
                resource.getResourceTypeId(),
                type == null ? null : type.getCode(),
                type == null ? null : type.getName(),
                type == null ? null : type.getCategory(),
                type == null ? null : type.getSlotMinutes(),
                resource.getName(),
                resource.getDescription(),
                resource.getCapacity(),
                resource.getAttributes() == null ? Map.of() : resource.getAttributes(),
                resource.isActive(),
                resource.getSortOrder(),
                resource.getVersion(),
                resource.getCreatedAt(),
                resource.getUpdatedAt()
        );
    }
}
