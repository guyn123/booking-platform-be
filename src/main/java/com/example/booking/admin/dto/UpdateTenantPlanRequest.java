package com.example.booking.admin.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public record UpdateTenantPlanRequest(
        @NotBlank(message = "Mã gói dịch vụ không được để trống")
        @Size(max = 32, message = "Mã gói dịch vụ tối đa 32 ký tự")
        String planCode,

        Instant planExpiresAt
) {
}
