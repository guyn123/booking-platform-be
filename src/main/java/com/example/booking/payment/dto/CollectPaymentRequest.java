package com.example.booking.payment.dto;

import com.example.booking.payment.entity.enums.PaymentKind;
import com.example.booking.payment.entity.enums.PaymentMethod;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CollectPaymentRequest(
        @NotNull(message = "Vui lòng chọn phương thức thanh toán (CASH hoặc VIETQR)")
        PaymentMethod method,

        @NotNull(message = "Vui lòng chọn loại thu (DEPOSIT, BALANCE hoặc FULL)")
        PaymentKind kind,

        @Min(value = 1, message = "Số tiền thu phải lớn hơn 0")
        Long amount,

        @Size(max = 120, message = "Mã giao dịch đối soát tối đa 120 ký tự")
        String providerTxnRef,

        @Size(max = 300, message = "Ghi chú tối đa 300 ký tự")
        String note
) {
}
