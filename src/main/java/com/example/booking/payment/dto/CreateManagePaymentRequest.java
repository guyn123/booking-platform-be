package com.example.booking.payment.dto;

import com.example.booking.payment.entity.enums.PaymentKind;
import com.example.booking.payment.entity.enums.PaymentMethod;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CreateManagePaymentRequest(
        @NotNull(message = "Vui lòng chọn phương thức thanh toán")
        PaymentMethod method,

        @NotNull(message = "Vui lòng chọn loại giao dịch (DEPOSIT, BALANCE, FULL)")
        PaymentKind kind,

        @Min(value = 1, message = "Số tiền thanh toán phải lớn hơn 0")
        Long amount,

        @Size(max = 300, message = "Ghi chú tối đa 300 ký tự")
        String note
) {
}
