package com.example.booking.payment.dto;

import jakarta.validation.constraints.Size;

public record CancelPaymentRequest(
        @Size(max = 300, message = "Lý do hủy giao dịch tối đa 300 ký tự")
        String reason
) {
}
