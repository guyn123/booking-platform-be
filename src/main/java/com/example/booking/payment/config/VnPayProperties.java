package com.example.booking.payment.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Cấu hình cổng thanh toán VNPay (đọc từ biến môi trường / {@code .env}).
 */
@ConfigurationProperties(prefix = "app.payment.vnpay")
public record VnPayProperties(
        boolean enabled,
        String paymentUrl,
        String tmnCode,
        String hashSecret,
        String returnUrl,
        String version
) {
    public boolean isConfigured() {
        return enabled
                && isNotBlank(paymentUrl)
                && isNotBlank(tmnCode)
                && isNotBlank(hashSecret)
                && isNotBlank(returnUrl);
    }

    public String resolvedVersion() {
        return isNotBlank(version) ? version.trim() : "2.1.0";
    }

    private static boolean isNotBlank(String value) {
        return value != null && !value.isBlank();
    }
}
