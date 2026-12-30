package com.example.booking.payment.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Phản hồi chuẩn định dạng IPN mà cổng VNPay yêu cầu ({@code RspCode}, {@code Message}).
 */
public record VnPayIpnResponse(
        @JsonProperty("RspCode") String rspCode,
        @JsonProperty("Message") String message
) {
}
