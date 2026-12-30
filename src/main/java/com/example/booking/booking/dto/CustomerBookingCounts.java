package com.example.booking.booking.dto;

public record CustomerBookingCounts(
        long all,
        long upcoming,
        long past,
        long cancelled
) {
}
