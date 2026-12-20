package com.example.booking.tenant.dto;

import com.example.booking.tenant.entity.Plan;
import com.example.booking.tenant.entity.Tenant;
import com.example.booking.tenant.entity.enums.TenantStatus;

import java.time.Instant;
import java.util.UUID;

public record TenantResponse(
        UUID id,
        String name,
        TenantStatus status,
        String planCode,
        String planName,
        Integer maxResources,
        boolean hasReports,
        Instant planExpiresAt,
        Instant createdAt,
        Instant updatedAt
) {
    public static TenantResponse from(Tenant tenant, Plan plan) {
        return new TenantResponse(
                tenant.getId(),
                tenant.getName(),
                tenant.getStatus(),
                tenant.getPlanCode(),
                plan != null ? plan.getName() : tenant.getPlanCode(),
                plan != null ? plan.getMaxResources() : null,
                plan != null && plan.isHasReports(),
                tenant.getPlanExpiresAt(),
                tenant.getCreatedAt(),
                tenant.getUpdatedAt()
        );
    }
}
