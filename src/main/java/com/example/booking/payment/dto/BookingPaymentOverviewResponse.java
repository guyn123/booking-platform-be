package com.example.booking.payment.dto;

import com.example.booking.booking.entity.enums.BookingStatus;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record BookingPaymentOverviewResponse(
        UUID bookingId,
        String bookingCode,
        BookingStatus bookingStatus,
        long priceTotal,
        long depositRequired,
        long netPaid,
        long remainingAmount,
        String paymentStatus,
        Instant confirmedAt,
        List<PaymentResponse> payments
) {
}
