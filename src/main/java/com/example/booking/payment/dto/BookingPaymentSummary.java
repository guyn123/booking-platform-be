package com.example.booking.payment.dto;

import java.util.UUID;

/**
 * Tổng hợp thanh toán của một đơn đặt chỗ đọc từ View {@code v_booking_payment}.
 */
public record BookingPaymentSummary(
        UUID bookingId,
        long netPaid,
        String paymentStatus
) {
    public static BookingPaymentSummary defaultFor(UUID bookingId, long priceTotal) {
        return new BookingPaymentSummary(bookingId, 0L, priceTotal == 0L ? "PAID" : "UNPAID");
    }
}
