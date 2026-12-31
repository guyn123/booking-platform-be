package com.example.booking.report.dto;

import java.time.LocalDate;

public record DailyReportPoint(
        LocalDate date,
        long bookingCount,
        long onlineCount,
        long staffCount,
        long cancelledCount,
        long noShowCount,
        long grossBookingValue,
        long netRevenueCollected,
        long bookedMinutes,
        long availableMinutes,
        double occupancyRatePercent
) {
}
