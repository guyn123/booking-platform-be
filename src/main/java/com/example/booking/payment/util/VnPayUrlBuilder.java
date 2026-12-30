package com.example.booking.payment.util;

import com.example.booking.payment.config.VnPayProperties;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Sinh URL thanh toán có chữ ký HMAC-SHA512 theo đặc tả cổng thanh toán VNPay v2.1.0.
 */
public final class VnPayUrlBuilder {

    private static final String HMAC_SHA512 = "HmacSHA512";
    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter VNPAY_TIME_FORMAT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private VnPayUrlBuilder() {
    }

    public record VnPayCreateCommand(
            String txnRef,
            long amountVnd,
            String orderInfo,
            Instant createdAt,
            Instant expiresAt,
            String clientIp
    ) {
    }

    public static String buildPaymentUrl(VnPayCreateCommand cmd, VnPayProperties properties) {
        Map<String, String> params = new TreeMap<>();
        params.put("vnp_Version", properties.resolvedVersion());
        params.put("vnp_Command", "pay");
        params.put("vnp_TmnCode", properties.tmnCode().trim());
        params.put("vnp_Amount", String.valueOf(cmd.amountVnd() * 100L));
        params.put("vnp_CurrCode", "VND");
        params.put("vnp_TxnRef", cmd.txnRef());
        params.put("vnp_OrderInfo", cmd.orderInfo());
        params.put("vnp_OrderType", "other");
        params.put("vnp_Locale", "vn");
        params.put("vnp_ReturnUrl", properties.returnUrl().trim());
        params.put("vnp_IpAddr", (cmd.clientIp() == null || cmd.clientIp().isBlank()) ? "127.0.0.1" : cmd.clientIp());
        params.put("vnp_CreateDate", VNPAY_TIME_FORMAT.format(cmd.createdAt().atZone(VN_ZONE)));
        if (cmd.expiresAt() != null && cmd.expiresAt().isAfter(cmd.createdAt())) {
            params.put("vnp_ExpireDate", VNPAY_TIME_FORMAT.format(cmd.expiresAt().atZone(VN_ZONE)));
        }

        StringJoiner hashData = new StringJoiner("&");
        StringJoiner query = new StringJoiner("&");
        for (Map.Entry<String, String> entry : params.entrySet()) {
            if (entry.getValue() == null || entry.getValue().isEmpty()) {
                continue;
            }
            String encodedKey = URLEncoder.encode(entry.getKey(), StandardCharsets.US_ASCII);
            String encodedValue = URLEncoder.encode(entry.getValue(), StandardCharsets.US_ASCII);
            hashData.add(entry.getKey() + "=" + encodedValue);
            query.add(encodedKey + "=" + encodedValue);
        }

        String secureHash = hmacSha512Hex(hashData.toString(), properties.hashSecret().trim());
        return properties.paymentUrl().trim() + "?" + query + "&vnp_SecureHash=" + secureHash;
    }

    public static boolean verifyIpnSignature(Map<String, String> params, String hashSecret) {
        if (params == null || hashSecret == null || hashSecret.isBlank()) {
            return false;
        }
        String receivedHash = params.get("vnp_SecureHash");
        if (receivedHash == null || receivedHash.isBlank()) {
            return false;
        }

        Map<String, String> sorted = new TreeMap<>();
        for (Map.Entry<String, String> entry : params.entrySet()) {
            String key = entry.getKey();
            String value = entry.getValue();
            if (key == null || value == null || value.isEmpty()) {
                continue;
            }
            if ("vnp_SecureHash".equals(key) || "vnp_SecureHashType".equals(key)) {
                continue;
            }
            if (key.startsWith("vnp_")) {
                sorted.put(key, value);
            }
        }

        StringJoiner hashData = new StringJoiner("&");
        for (Map.Entry<String, String> entry : sorted.entrySet()) {
            String encodedValue = URLEncoder.encode(entry.getValue(), StandardCharsets.US_ASCII);
            hashData.add(entry.getKey() + "=" + encodedValue);
        }

        String expected = hmacSha512Hex(hashData.toString(), hashSecret.trim());
        return MessageDigest.isEqual(
                expected.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8),
                receivedHash.trim().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8)
        );
    }

    public static String hmacSha512Hex(String payload, String secret) {
        try {
            Mac mac = Mac.getInstance(HMAC_SHA512);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_SHA512));
            byte[] digest = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Unable to compute HMAC-SHA512 signature", ex);
        }
    }
}
