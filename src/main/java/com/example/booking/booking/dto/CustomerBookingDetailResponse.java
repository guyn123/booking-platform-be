package com.example.booking.booking.dto;

import com.example.booking.payment.dto.PaymentResponse;

import java.util.List;

public record CustomerBookingDetailResponse(
        PublicBookingDetailResponse booking,
        String venueCoverImageUrl,
        long remainingAmount,
        List<PaymentResponse> payments
) {
}
