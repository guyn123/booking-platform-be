package com.example.booking.payment.util;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.*;

/**
 * Tiện ích ký và kiểm chứng chữ ký HMAC-SHA256 theo chuẩn API v2 của payOS.
 */
public final class PayOsSignatureUtils {

    private static final String HMAC_SHA256 = "HmacSHA256";

    private PayOsSignatureUtils() {
    }

    /**
     * Ký payload tạo payment link payOS v2 theo thứ tự khóa alphabet:
     * {@code amount=...&cancelUrl=...&description=...&orderCode=...&returnUrl=...}
     */
    public static String signCreatePaymentRequest(
            long amount,
            String cancelUrl,
            String description,
            long orderCode,
            String returnUrl,
            String checksumKey
    ) {
        String canonical = "amount=" + amount
                + "&cancelUrl=" + nullToEmpty(cancelUrl)
                + "&description=" + nullToEmpty(description)
                + "&orderCode=" + orderCode
                + "&returnUrl=" + nullToEmpty(returnUrl);
        return hmacSha256Hex(canonical, checksumKey);
    }

    /**
     * Ký tập dữ liệu bất kỳ theo thứ tự khóa alphabet (dùng chung cho tạo giao dịch và xác minh webhook).
     */
    public static String signSortedData(Map<String, Object> data, String checksumKey) {
        TreeMap<String, Object> sorted = new TreeMap<>(data);
        StringJoiner joiner = new StringJoiner("&");
        for (Map.Entry<String, Object> entry : sorted.entrySet()) {
            Object val = entry.getValue();
            String formatted = (val == null || "null".equals(val) || "undefined".equals(val))
                    ? ""
                    : String.valueOf(val);
            joiner.add(entry.getKey() + "=" + formatted);
        }
        return hmacSha256Hex(joiner.toString(), checksumKey);
    }

    public static boolean verifySignature(String expectedHex, String actualHex) {
        if (expectedHex == null || actualHex == null || expectedHex.isBlank() || actualHex.isBlank()) {
            return false;
        }
        byte[] expected = expectedHex.trim().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8);
        byte[] actual = actualHex.trim().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expected, actual);
    }

    private static String hmacSha256Hex(String payload, String secret) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalArgumentException("Checksum key must not be blank");
        }
        try {
            Mac mac = Mac.getInstance(HMAC_SHA256);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_SHA256));
            byte[] digest = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Unable to compute HMAC-SHA256 signature", ex);
        }
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
