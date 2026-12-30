package com.example.booking.venue.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record UpdateVenueBankAccountRequest(
        @NotBlank(message = "Mã BIN ngân hàng không được để trống")
        @Pattern(regexp = "^\\d{6}$", message = "Mã BIN ngân hàng phải gồm đúng 6 chữ số (chuẩn Napas)")
        String bankBin,

        @NotBlank(message = "Số tài khoản ngân hàng không được để trống")
        @Pattern(
                regexp = "^[A-Za-z0-9\\s]{4,40}$",
                message = "Số tài khoản ngân hàng chỉ gồm chữ hoặc số (4–32 ký tự)"
        )
        String bankAccountNo,

        @NotBlank(message = "Tên chủ tài khoản không được để trống")
        @Size(min = 2, max = 100, message = "Tên chủ tài khoản phải từ 2 đến 100 ký tự")
        String bankAccountName,

        Long version
) {
}
