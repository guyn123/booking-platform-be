package com.example.booking.booking.dto;

public record BookingConfirmResponse(
        PublicBookingDetailResponse booking,
        String manageToken
) {
}
