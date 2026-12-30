package com.example.booking.payment.dto;

import com.example.booking.booking.entity.enums.BookingStatus;

import java.util.UUID;

public record WebhookReconcileResponse(
        boolean processed,
        boolean alreadyProcessed,
        boolean testPing,
        String provider,
        String providerTxnRef,
        UUID paymentId,
        UUID bookingId,
        BookingStatus bookingStatus,
        Long netPaid,
        String paymentStatus
) {
}
