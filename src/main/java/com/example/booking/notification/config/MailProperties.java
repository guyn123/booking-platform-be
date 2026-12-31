package com.example.booking.notification.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Cấu hình gửi email và tiến trình nền xử lý hàng đợi {@code email_outbox}.
 */
@ConfigurationProperties(prefix = "app.mail")
public record MailProperties(
        String mode,
        String fromAddress,
        String fromName,
        String frontendBaseUrl,
        boolean outboxEnabled,
        long outboxPollIntervalMs,
        int outboxBatchSize,
        short outboxMaxAttempts,
        long outboxBaseRetrySeconds
) {
    public MailProperties {
        if (mode == null || mode.isBlank()) mode = "log";
        if (fromAddress == null || fromAddress.isBlank()) fromAddress = "no-reply@datcho.local";
        if (fromName == null || fromName.isBlank()) fromName = "ĐặtChỗ";
        if (frontendBaseUrl == null || frontendBaseUrl.isBlank()) frontendBaseUrl = "http://localhost:3000";
        if (outboxPollIntervalMs <= 0) outboxPollIntervalMs = 5000L;
        if (outboxBatchSize <= 0) outboxBatchSize = 20;
        if (outboxMaxAttempts <= 0) outboxMaxAttempts = 5;
        if (outboxBaseRetrySeconds <= 0) outboxBaseRetrySeconds = 30L;
    }

    public boolean isSmtpMode() {
        return "smtp".equalsIgnoreCase(mode.trim());
    }

    public String normalizedFrontendBaseUrl() {
        String trimmed = frontendBaseUrl.trim();
        return trimmed.endsWith("/") ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
    }
}
