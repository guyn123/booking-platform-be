package com.example.booking.payment.dto;

import jakarta.validation.constraints.Size;

public record ConfirmPaymentRequest(
        @Size(max = 120, message = "Mã giao dịch đối soát tối đa 120 ký tự")
        String providerTxnRef,

        @Size(max = 300, message = "Ghi chú tối đa 300 ký tự")
        String note
) {
}
