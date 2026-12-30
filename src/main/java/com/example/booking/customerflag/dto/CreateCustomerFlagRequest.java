package com.example.booking.customerflag.dto;

import com.example.booking.customerflag.entity.enums.CustomerFlagAction;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CreateCustomerFlagRequest(
        @Email(message = "Email không đúng định dạng")
        @Size(max = 150, message = "Email tối đa 150 ký tự")
        String email,

        @Size(max = 25, message = "Số điện thoại tối đa 25 ký tự")
        String phone,

        @NotNull(message = "Vui lòng chọn hành động áp dụng (REQUIRE_DEPOSIT hoặc BLOCK)")
        CustomerFlagAction action,

        @Min(value = 0, message = "Số lần no-show không được âm")
        Short noShowCount,

        @Size(max = 500, message = "Lý do tối đa 500 ký tự")
        String reason
) {
}
