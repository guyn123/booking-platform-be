package com.example.booking.payment.dto;

import com.example.booking.payment.entity.Payment;
import com.example.booking.payment.entity.enums.PaymentKind;
import com.example.booking.payment.entity.enums.PaymentMethod;
import com.example.booking.payment.entity.enums.PaymentStatus;
import com.example.booking.payment.util.VietnamBankCatalog;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record PaymentResponse(
        UUID id,
        UUID bookingId,
        String bookingCode,
        PaymentKind kind,
        PaymentMethod method,
        long amount,
        PaymentStatus status,
        String provider,
        String providerTxnRef,
        String qrCode,
        String qrImageUrl,
        String checkoutUrl,
        String bankBin,
        String bankShortName,
        String bankAccountNo,
        String bankAccountName,
        String transferContent,
        Instant expiresAt,
        Instant paidAt,
        Instant createdAt,
        boolean reused
) {
    public static PaymentResponse from(Payment payment, String bookingCode, boolean reused) {
        Map<String, Object> payload = payment.getProviderPayload() == null ? Map.of() : payment.getProviderPayload();
        String bankBin = stringField(payload, "bankBin");
        String bankShortName = stringField(payload, "bankShortName");
        if (bankShortName == null && bankBin != null) {
            bankShortName = VietnamBankCatalog.resolveShortName(bankBin);
        }

        return new PaymentResponse(
                payment.getId(),
                payment.getBookingId(),
                bookingCode,
                payment.getKind(),
                payment.getMethod(),
                payment.getAmount(),
                payment.getStatus(),
                stringField(payload, "provider"),
                payment.getProviderTxnRef(),
                stringField(payload, "qrCode"),
                stringField(payload, "qrImageUrl"),
                stringField(payload, "checkoutUrl"),
                bankBin,
                bankShortName,
                stringField(payload, "bankAccountNo"),
                stringField(payload, "bankAccountName"),
                stringField(payload, "transferContent"),
                instantField(payload, "expiresAt"),
                payment.getPaidAt(),
                payment.getCreatedAt(),
                reused
        );
    }

    private static String stringField(Map<String, Object> map, String key) {
        Object value = map.get(key);
        if (value == null) {
            return null;
        }
        String str = value.toString().trim();
        return str.isEmpty() ? null : str;
    }

    private static Instant instantField(Map<String, Object> map, String key) {
        String str = stringField(map, key);
        if (str == null) {
            return null;
        }
        try {
            return Instant.parse(str);
        } catch (Exception ex) {
            return null;
        }
    }
}
