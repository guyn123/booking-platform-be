package com.example.booking.report.dto;

public record HourlyDemandPoint(
        int hour,
        String label,
        long bookingCount,
        long grossBookingValue
) {
}
