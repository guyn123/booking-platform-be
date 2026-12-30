package com.example.booking.payment.util;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Sinh chuỗi QR động chuẩn EMVCo / NAPAS VietQR 247 (QRIBFTTA) kèm CRC-16/CCITT-FALSE
 * và đường dẫn ảnh nhanh VietQR (fallback khi không dùng cổng payOS).
 */
public final class VietQrPayloadBuilder {

    private static final Pattern BANK_BIN_PATTERN = Pattern.compile("^\\d{6}$");
    private static final Pattern NON_ASCII_MARKS = Pattern.compile("\\p{InCombiningDiacriticalMarks}+");
    private static final Pattern UNSAFE_CONTENT_CHARS = Pattern.compile("[^A-Z0-9\\- ]");
    private static final String NAPAS_GUID = "A000000727";
    private static final String SERVICE_ACCOUNT_TRANSFER = "QRIBFTTA";
    private static final String CURRENCY_VND = "704";

    private VietQrPayloadBuilder() {
    }

    /**
     * Tạo nội dung chuyển khoản ngắn gọn (<= 25 ký tự ASCII) luôn chứa mã đơn {@code bookingCode}
     * để tương thích cả NAPAS 247 lẫn giới hạn mô tả 25 ký tự của payOS.
     */
    public static String buildTransferContent(String bookingCode) {
        String cleanCode = sanitizeAscii(bookingCode);
        if (cleanCode.isEmpty()) {
            return "DATCHO";
        }
        String content = "DATCHO " + cleanCode;
        return content.length() <= 25 ? content : cleanCode.substring(0, Math.min(25, cleanCode.length()));
    }

    /**
     * Sinh chuỗi EMVCo VietQR 247 động (Point of Initiation = 12) với số tiền và nội dung chuyển khoản cố định.
     */
    public static String buildDynamicQr(
            String bankBin,
            String bankAccountNo,
            long amountVnd,
            String transferContent
    ) {
        if (bankBin == null || !BANK_BIN_PATTERN.matcher(bankBin.trim()).matches()) {
            throw new IllegalArgumentException("Bank BIN must be a 6-digit Napas code");
        }
        if (bankAccountNo == null || bankAccountNo.isBlank()) {
            throw new IllegalArgumentException("Bank account number must not be blank");
        }
        if (amountVnd <= 0) {
            throw new IllegalArgumentException("Amount must be positive");
        }

        String normalizedBin = bankBin.trim();
        String normalizedAccount = bankAccountNo.replaceAll("\\s+", "").trim().toUpperCase(Locale.ROOT);
        String sanitizedContent = sanitizeAscii(transferContent);
        if (sanitizedContent.length() > 50) {
            sanitizedContent = sanitizedContent.substring(0, 50).trim();
        }

        String beneficiaryOrg = tlv("00", normalizedBin) + tlv("01", normalizedAccount);
        String merchantAccountInfo = tlv("00", NAPAS_GUID)
                + tlv("01", beneficiaryOrg)
                + tlv("02", SERVICE_ACCOUNT_TRANSFER);

        StringBuilder payload = new StringBuilder();
        payload.append(tlv("00", "01")); // Payload Format Indicator
        payload.append(tlv("01", "12")); // Dynamic QR
        payload.append(tlv("38", merchantAccountInfo));
        payload.append(tlv("53", CURRENCY_VND));
        payload.append(tlv("54", String.valueOf(amountVnd)));
        payload.append(tlv("58", "VN"));

        if (!sanitizedContent.isEmpty()) {
            payload.append(tlv("62", tlv("08", sanitizedContent)));
        }

        payload.append("6304");
        payload.append(crc16CcittFalse(payload.toString()));
        return payload.toString();
    }

    /**
     * Đường dẫn ảnh VietQR nhanh (compact2) để hiển thị dự phòng hoặc tải về.
     */
    public static String buildQuickLinkImageUrl(
            String bankBin,
            String bankAccountNo,
            long amountVnd,
            String transferContent,
            String bankAccountName
    ) {
        String normalizedBin = bankBin.trim();
        String normalizedAccount = bankAccountNo.replaceAll("\\s+", "").trim();
        StringBuilder sb = new StringBuilder("https://img.vietqr.io/image/")
                .append(normalizedBin)
                .append('-')
                .append(normalizedAccount)
                .append("-compact2.png?amount=")
                .append(amountVnd);

        String sanitizedContent = sanitizeAscii(transferContent);
        if (!sanitizedContent.isEmpty()) {
            sb.append("&addInfo=").append(URLEncoder.encode(sanitizedContent, StandardCharsets.UTF_8));
        }
        if (bankAccountName != null && !bankAccountName.isBlank()) {
            sb.append("&accountName=").append(URLEncoder.encode(bankAccountName.trim(), StandardCharsets.UTF_8));
        }
        return sb.toString();
    }

    /**
     * Tính checksum CRC-16/CCITT-FALSE (polynomial 0x1021, init 0xFFFF, không XOR cuối).
     */
    public static String crc16CcittFalse(String input) {
        int crc = 0xFFFF;
        byte[] bytes = input.getBytes(StandardCharsets.UTF_8);
        for (byte b : bytes) {
            crc ^= (b & 0xFF) << 8;
            for (int i = 0; i < 8; i++) {
                if ((crc & 0x8000) != 0) {
                    crc = ((crc << 1) ^ 0x1021) & 0xFFFF;
                } else {
                    crc = (crc << 1) & 0xFFFF;
                }
            }
        }
        return String.format("%04X", crc);
    }

    public static String sanitizeAscii(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String normalized = Normalizer.normalize(raw, Normalizer.Form.NFD)
                .replace('đ', 'd')
                .replace('Đ', 'D');
        String withoutDiacritics = NON_ASCII_MARKS.matcher(normalized).replaceAll("");
        return UNSAFE_CONTENT_CHARS.matcher(withoutDiacritics.toUpperCase(Locale.ROOT))
                .replaceAll(" ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private static String tlv(String id, String value) {
        int length = value.length();
        if (length > 99) {
            throw new IllegalArgumentException("EMVCo TLV value exceeds 99 characters for tag " + id);
        }
        return String.format("%s%02d%s", id, length, value);
    }
}
