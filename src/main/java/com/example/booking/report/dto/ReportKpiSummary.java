package com.example.booking.report.dto;

public record ReportKpiSummary(
        long totalBookings,
        long confirmedCount,
        long completedCount,
        long cancelledCount,
        long noShowCount,
        long onlineBookings,
        long staffBookings,
        double cancellationRatePercent,
        double noShowRatePercent,
        long grossBookingValue,
        long netRevenueCollected,
        long outstandingBalance,
        long refundedAmount,
        long totalBookedMinutes,
        long totalAvailableMinutes,
        double occupancyRatePercent
) {
}
