package com.example.booking.report.dto;

import com.example.booking.resource.dto.TenantResourceUsageResponse;

import java.util.List;

public record OwnerPlanOverviewResponse(
        PlanCatalogItemResponse currentPlan,
        TenantResourceUsageResponse usage,
        List<PlanCatalogItemResponse> availablePlans
) {
}
