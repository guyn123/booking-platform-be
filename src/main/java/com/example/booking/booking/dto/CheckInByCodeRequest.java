package com.example.booking.booking.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CheckInByCodeRequest(
        @NotBlank(message = "Mã đặt chỗ không được để trống")
        @Size(max = 40, message = "Mã đặt chỗ không hợp lệ")
        String code
) {
}
