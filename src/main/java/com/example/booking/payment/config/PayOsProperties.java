package com.example.booking.payment.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Cấu hình tích hợp cổng thanh toán VietQR PRO qua payOS (đọc từ biến môi trường / {@code .env}).
 */
@ConfigurationProperties(prefix = "app.payment.payos")
public record PayOsProperties(
        boolean enabled,
        String baseUrl,
        String clientId,
        String apiKey,
        String checksumKey,
        String returnUrl,
        String cancelUrl,
        int connectTimeoutMs,
        int readTimeoutMs
) {
    public boolean isConfigured() {
        return enabled
                && isNotBlank(baseUrl)
                && isNotBlank(clientId)
                && isNotBlank(apiKey)
                && isNotBlank(checksumKey);
    }

    public String resolvedReturnUrl() {
        return isNotBlank(returnUrl) ? returnUrl.trim() : "http://localhost:3000/thanh-toan/ket-qua";
    }

    public String resolvedCancelUrl() {
        return isNotBlank(cancelUrl) ? cancelUrl.trim() : "http://localhost:3000/thanh-toan/ket-qua";
    }

    private static boolean isNotBlank(String value) {
        return value != null && !value.isBlank();
    }
}
