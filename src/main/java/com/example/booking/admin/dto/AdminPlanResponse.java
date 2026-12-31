package com.example.booking.admin.dto;

import com.example.booking.tenant.entity.Plan;

import java.time.Instant;

public record AdminPlanResponse(
        String code,
        String name,
        Integer maxResources,
        boolean hasReports,
        long priceVndPerMonth,
        boolean active,
        long tenantCount,
        Instant createdAt
) {
    public static AdminPlanResponse from(Plan plan, long tenantCount) {
        return new AdminPlanResponse(
                plan.getCode(),
                plan.getName(),
                plan.getMaxResources(),
                plan.isHasReports(),
                plan.getPriceVndPerMonth(),
                plan.isActive(),
                tenantCount,
                plan.getCreatedAt()
        );
    }
}
