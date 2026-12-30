package com.example.booking.payment.dto;

import com.example.booking.payment.entity.enums.PaymentKind;
import com.example.booking.payment.entity.enums.PaymentMethod;
import jakarta.validation.constraints.*;

public record CreatePublicPaymentRequest(
        @NotBlank(message = "Thiếu mã phiên giữ chỗ (holdToken)")
        String holdToken,

        @NotNull(message = "Vui lòng chọn phương thức thanh toán")
        PaymentMethod method,

        PaymentKind kind,

        @Size(max = 120, message = "Họ tên tối đa 120 ký tự")
        String guestName,

        @Size(max = 20, message = "Số điện thoại tối đa 20 ký tự")
        String guestPhone,

        @Email(message = "Email không đúng định dạng")
        @Size(max = 150, message = "Email tối đa 150 ký tự")
        String guestEmail,

        @Min(value = 1, message = "Số người tham gia phải lớn hơn 0")
        @Max(value = 200, message = "Số người tham gia tối đa 200")
        Short participants,

        @Size(max = 200, message = "Mục đích sử dụng tối đa 200 ký tự")
        String purpose,

        @Size(max = 500, message = "Ghi chú tối đa 500 ký tự")
        String note
) {
}
