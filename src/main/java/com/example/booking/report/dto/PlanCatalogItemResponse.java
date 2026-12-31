package com.example.booking.report.dto;

import com.example.booking.tenant.entity.Plan;

public record PlanCatalogItemResponse(
        String code,
        String name,
        Integer maxResources,
        boolean hasReports,
        long priceVndPerMonth
) {
    public static PlanCatalogItemResponse from(Plan plan) {
        return new PlanCatalogItemResponse(
                plan.getCode(),
                plan.getName(),
                plan.getMaxResources(),
                plan.isHasReports(),
                plan.getPriceVndPerMonth()
        );
    }
}
