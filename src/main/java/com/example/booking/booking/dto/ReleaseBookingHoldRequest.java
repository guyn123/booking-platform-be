package com.example.booking.booking.dto;

import jakarta.validation.constraints.NotBlank;

public record ReleaseBookingHoldRequest(
        @NotBlank(message = "holdToken không được để trống")
        String holdToken
) {
}
