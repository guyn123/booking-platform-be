package com.example.booking.admin.dto;

import com.example.booking.tenant.entity.enums.TenantStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record UpdateTenantStatusRequest(
        @NotNull(message = "Trạng thái tổ chức không được để trống")
        TenantStatus status,

        @Size(max = 500, message = "Lý do tạm ngưng tối đa 500 ký tự")
        String suspendedReason
) {
}
