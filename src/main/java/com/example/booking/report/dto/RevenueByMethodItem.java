package com.example.booking.report.dto;

import com.example.booking.payment.entity.enums.PaymentMethod;

public record RevenueByMethodItem(
        PaymentMethod method,
        String label,
        long netAmount,
        long transactionCount
) {
}
