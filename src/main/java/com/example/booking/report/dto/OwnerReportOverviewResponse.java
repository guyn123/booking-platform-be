package com.example.booking.report.dto;

import com.example.booking.resource.dto.TenantResourceUsageResponse;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record OwnerReportOverviewResponse(
        LocalDate fromDate,
        LocalDate toDate,
        UUID venueId,
        String scopeLabel,
        TenantResourceUsageResponse usage,
        ReportKpiSummary summary,
        List<RevenueByMethodItem> revenueByMethod,
        List<DailyReportPoint> dailySeries,
        List<ResourceReportRow> resourceBreakdown,
        List<HourlyDemandPoint> peakHours
) {
}
