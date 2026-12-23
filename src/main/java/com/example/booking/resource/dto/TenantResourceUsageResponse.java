package com.example.booking.resource.dto;

import com.example.booking.resource.repository.TenantResourceUsageRepository.TenantResourceUsage;

import java.util.UUID;

public record TenantResourceUsageResponse(
        UUID tenantId,
        String planCode,
        long activeResources,
        Integer maxResources,
        Long remainingResources,
        boolean hasReports
) {
    public static TenantResourceUsageResponse from(TenantResourceUsage usage) {
        return new TenantResourceUsageResponse(
                usage.tenantId(),
                usage.planCode(),
                usage.activeResources(),
                usage.maxResources(),
                usage.remainingResources(),
                usage.hasReports()
        );
    }
}
