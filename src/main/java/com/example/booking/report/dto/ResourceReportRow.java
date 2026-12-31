package com.example.booking.report.dto;

import java.util.UUID;

public record ResourceReportRow(
        UUID resourceId,
        String resourceName,
        String resourceTypeName,
        UUID venueId,
        String venueName,
        boolean active,
        long bookingCount,
        long completedCount,
        long cancelledCount,
        long noShowCount,
        long grossBookingValue,
        long netRevenueCollected,
        long bookedMinutes,
        long availableMinutes,
        double occupancyRatePercent
) {
}
