package com.example.booking.tenant.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateTenantRequest(
        @NotBlank(message = "Tên tổ chức không được để trống")
        @Size(max = 120, message = "Tên tổ chức tối đa 120 ký tự")
        String name
) {
}
