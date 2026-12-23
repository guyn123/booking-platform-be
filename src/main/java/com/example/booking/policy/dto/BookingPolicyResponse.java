package com.example.booking.policy.dto;

import com.example.booking.policy.entity.BookingPolicy;
import com.example.booking.resource.entity.ResourceType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record BookingPolicyResponse(
        UUID id,
        UUID tenantId,
        UUID venueId,
        UUID resourceTypeId,
        String resourceTypeCode,
        String resourceTypeName,
        Short slotMinutes,
        boolean requireLogin,
        short holdMinutes,
        Short minDurationMinutes,
        Short maxDurationMinutes,
        BigDecimal maxHoursPerWeek,
        int minAdvanceMinutes,
        int maxAdvanceDays,
        int freeCancelHours,
        short depositPercent,
        Map<String, Object> extra,
        Instant createdAt,
        Instant updatedAt
) {
    public static BookingPolicyResponse from(BookingPolicy policy, ResourceType resourceType) {
        return new BookingPolicyResponse(
                policy.getId(),
                policy.getTenantId(),
                policy.getVenueId(),
                policy.getResourceTypeId(),
                resourceType == null ? null : resourceType.getCode(),
                resourceType == null ? null : resourceType.getName(),
                resourceType == null ? null : resourceType.getSlotMinutes(),
                policy.isRequireLogin(),
                policy.getHoldMinutes(),
                policy.getMinDurationMinutes(),
                policy.getMaxDurationMinutes(),
                policy.getMaxHoursPerWeek(),
                policy.getMinAdvanceMinutes(),
                policy.getMaxAdvanceDays(),
                policy.getFreeCancelHours(),
                policy.getDepositPercent(),
                policy.getExtra() == null ? Map.of() : policy.getExtra(),
                policy.getCreatedAt(),
                policy.getUpdatedAt()
        );
    }
}
