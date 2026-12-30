package com.example.booking.staff.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Yêu cầu tạo lời mời nhân viên mới trong phạm vi tổ chức của OWNER.
 */
public record CreateStaffInvitationRequest(
        @NotBlank(message = "Email nhân viên không được để trống")
        @Email(message = "Email nhân viên không đúng định dạng")
        @Size(max = 255, message = "Email tối đa 255 ký tự")
        String email,

        @Min(value = 1, message = "Thời hạn lời mời tối thiểu 1 giờ")
        @Max(value = 336, message = "Thời hạn lời mời tối đa 336 giờ (14 ngày)")
        Integer expiresInHours
) {
}
