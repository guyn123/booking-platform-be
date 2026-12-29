package com.example.booking.booking.dto;

import jakarta.validation.constraints.Size;

public record CancelPublicBookingRequest(
        @Size(max = 500, message = "Lý do hủy tối đa 500 ký tự")
        String reason
) {
}
