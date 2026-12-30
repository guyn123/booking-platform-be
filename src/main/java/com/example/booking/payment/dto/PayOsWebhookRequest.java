package com.example.booking.payment.dto;

import java.util.Map;

/**
 * Payload Webhook chuẩn payOS v2.
 */
public record PayOsWebhookRequest(
        String code,
        String desc,
        Boolean success,
        Map<String, Object> data,
        String signature
) {
}
