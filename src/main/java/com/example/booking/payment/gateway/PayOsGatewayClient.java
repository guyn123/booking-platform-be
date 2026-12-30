package com.example.booking.payment.gateway;

import java.time.Instant;

/**
 * Cổng giao tiếp tạo link / mã VietQR PRO trên payOS v2.
 */
public interface PayOsGatewayClient {

    PayOsPaymentLinkResult createPaymentLink(PayOsCreateLinkCommand command);

    record PayOsCreateLinkCommand(
            long orderCode,
            long amount,
            String description,
            String buyerName,
            String buyerEmail,
            String buyerPhone,
            String itemName,
            Instant expiresAt,
            String returnUrl,
            String cancelUrl
    ) {
    }

    record PayOsPaymentLinkResult(
            long orderCode,
            String paymentLinkId,
            String checkoutUrl,
            String qrCode,
            String bin,
            String accountNumber,
            String accountName,
            String status
    ) {
    }
}
