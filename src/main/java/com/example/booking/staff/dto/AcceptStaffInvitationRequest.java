package com.example.booking.staff.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Yêu cầu chấp nhận lời mời nhân viên qua liên kết công khai.
 * - Với tài khoản mới: bắt buộc nhập {@code fullName} và {@code password} (>= 8 ký tự).
 * - Với tài khoản CUSTOMER đã tồn tại: bắt buộc nhập {@code password} hiện tại để xác minh chính chủ.
 */
public record AcceptStaffInvitationRequest(
        @Size(max = 120, message = "Họ tên tối đa 120 ký tự")
        String fullName,

        @Size(max = 20, message = "Số điện thoại tối đa 20 ký tự")
        String phone,

        @NotBlank(message = "Mật khẩu không được để trống")
        @Size(max = 100, message = "Mật khẩu tối đa 100 ký tự")
        String password
) {
}
