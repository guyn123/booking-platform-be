package com.example.booking.staff.dto;

import com.example.booking.auth.entity.enums.UserStatus;
import jakarta.validation.constraints.NotNull;

/**
 * Yêu cầu khóa hoặc mở khóa tài khoản nhân viên ({@code ACTIVE} / {@code LOCKED}).
 */
public record UpdateStaffStatusRequest(
        @NotNull(message = "Trạng thái tài khoản không được để trống")
        UserStatus status
) {
}
