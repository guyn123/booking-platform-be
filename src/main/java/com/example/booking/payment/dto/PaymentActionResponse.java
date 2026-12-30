package com.example.booking.payment.dto;

public record PaymentActionResponse(
        PaymentResponse payment,
        BookingPaymentOverviewResponse overview,
        boolean alreadyProcessed
) {
}
