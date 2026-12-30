package com.example.booking.payment.controller;

import com.example.booking.common.api.ApiResponse;
import com.example.booking.payment.dto.PayOsWebhookRequest;
import com.example.booking.payment.dto.VnPayIpnResponse;
import com.example.booking.payment.dto.WebhookReconcileResponse;
import com.example.booking.payment.service.PaymentReconciliationService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * Webhook công khai cho các cổng thanh toán tự động đối soát giao dịch (payOS v2 & VNPay IPN).
 * Mọi yêu cầu đều được xác minh chữ ký mật mã (HMAC-SHA256 / HMAC-SHA512) trước khi ghi nhận.
 */
@RestController
@RequestMapping("/api/v1/public/payments")
@RequiredArgsConstructor
public class PaymentWebhookController {

    private final PaymentReconciliationService reconciliationService;

    @PostMapping("/payos/webhook")
    public ApiResponse<WebhookReconcileResponse> handlePayOsWebhook(@RequestBody PayOsWebhookRequest request) {
        WebhookReconcileResponse result = reconciliationService.reconcilePayOsWebhook(request);
        String msg = result.testPing()
                ? "Xác thực webhook payOS thành công"
                : (result.alreadyProcessed() ? "Giao dịch đã được đối soát trước đó" : "Đối soát giao dịch payOS thành công");
        return ApiResponse.ok(msg, result);
    }

    @GetMapping("/vnpay/ipn")
    public VnPayIpnResponse handleVnPayIpn(@RequestParam Map<String, String> params) {
        return reconciliationService.reconcileVnPayIpn(params);
    }
}
