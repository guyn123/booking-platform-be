package com.example.booking.pricing.dto;

import com.example.booking.pricing.entity.PricingRule;
import com.example.booking.resource.entity.Resource;
import com.example.booking.resource.entity.ResourceType;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

public record PricingRuleResponse(
        UUID id,
        UUID tenantId,
        UUID venueId,
        UUID resourceTypeId,
        String resourceTypeName,
        UUID resourceId,
        String resourceName,
        String name,
        List<Short> daysOfWeek,
        LocalTime startTime,
        LocalTime endTime,
        long pricePerHour,
        int priority,
        LocalDate validFrom,
        LocalDate validTo,
        boolean active,
        Instant createdAt,
        Instant updatedAt
) {
    public static PricingRuleResponse from(
            PricingRule rule,
            ResourceType resourceType,
            Resource resource
    ) {
        return new PricingRuleResponse(
                rule.getId(),
                rule.getTenantId(),
                rule.getVenueId(),
                rule.getResourceTypeId(),
                resourceType == null ? null : resourceType.getName(),
                rule.getResourceId(),
                resource == null ? null : resource.getName(),
                rule.getName(),
                rule.getDaysOfWeek() == null ? List.of() : rule.getDaysOfWeek(),
                rule.getStartTime(),
                rule.getEndTime(),
                rule.getPricePerHour(),
                rule.getPriority(),
                rule.getValidFrom(),
                rule.getValidTo(),
                rule.isActive(),
                rule.getCreatedAt(),
                rule.getUpdatedAt()
        );
    }
}
