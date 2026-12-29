package com.example.booking.booking.dto;

import jakarta.validation.constraints.*;

public record ConfirmBookingRequest(
        @NotBlank(message = "holdToken không được để trống")
        String holdToken,

        @Size(max = 120, message = "Họ tên tối đa 120 ký tự")
        String guestName,

        @Size(max = 30, message = "Số điện thoại tối đa 30 ký tự")
        String guestPhone,

        @Email(message = "Email không đúng định dạng")
        @Size(max = 255, message = "Email tối đa 255 ký tự")
        String guestEmail,

        @Min(value = 1, message = "Số người tham gia phải lớn hơn 0")
        @Max(value = 500, message = "Số người tham gia tối đa 500")
        Short participants,

        @Size(max = 255, message = "Mục đích sử dụng tối đa 255 ký tự")
        String purpose,

        @Size(max = 1000, message = "Ghi chú tối đa 1000 ký tự")
        String note
) {
}
