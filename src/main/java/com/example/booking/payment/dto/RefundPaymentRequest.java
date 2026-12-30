package com.example.booking.payment.dto;

import com.example.booking.payment.entity.enums.PaymentMethod;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record RefundPaymentRequest(
        @NotNull(message = "Vui lòng chọn phương thức hoàn tiền")
        PaymentMethod method,

        @NotNull(message = "Vui lòng nhập số tiền hoàn")
        @Min(value = 1, message = "Số tiền hoàn phải lớn hơn 0")
        Long amount,

        @Size(max = 300, message = "Lý do hoàn tiền tối đa 300 ký tự")
        String reason,

        @Size(max = 120, message = "Mã giao dịch hoàn tiền tối đa 120 ký tự")
        String providerTxnRef
) {
}
