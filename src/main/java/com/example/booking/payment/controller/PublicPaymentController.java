package com.example.booking.payment.controller;

import com.example.booking.common.api.ApiResponse;
import com.example.booking.payment.dto.BookingPaymentOverviewResponse;
import com.example.booking.payment.dto.CreatePublicPaymentRequest;
import com.example.booking.payment.dto.PaymentResponse;
import com.example.booking.payment.dto.VietnamBankInfo;
import com.example.booking.payment.service.PaymentInitService;
import com.example.booking.payment.service.PaymentReconciliationService;
import com.example.booking.payment.util.VietnamBankCatalog;
import com.example.booking.security.SecurityUtils;
import com.example.booking.security.UserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/**
 * Public REST API cho danh mục ngân hàng Việt Nam và khởi tạo / tra cứu thanh toán trong phiên giữ chỗ.
 */
@RestController
@RequestMapping("/api/v1/public")
@RequiredArgsConstructor
public class PublicPaymentController {

    private final PaymentInitService paymentInitService;
    private final PaymentReconciliationService reconciliationService;

    @GetMapping("/payments/banks")
    public ApiResponse<List<VietnamBankInfo>> listBanks() {
        return ApiResponse.ok(VietnamBankCatalog.listAll());
    }

    @PostMapping("/bookings/{bookingId}/payments")
    public ResponseEntity<ApiResponse<PaymentResponse>> initializePublicPayment(
            @PathVariable UUID bookingId,
            @Valid @RequestBody CreatePublicPaymentRequest request
    ) {
        UUID authenticatedUserId = SecurityUtils.getOptionalCurrentPrincipal()
                .map(UserPrincipal::getId)
                .orElse(null);

        PaymentResponse response = paymentInitService.initializePublicPayment(bookingId, request, authenticatedUserId);
        HttpStatus status = response.reused() ? HttpStatus.OK : HttpStatus.CREATED;
        String message = response.reused()
                ? "Sử dụng lại phiên thanh toán đang chờ"
                : "Khởi tạo giao dịch thanh toán thành công";

        return ResponseEntity.status(status).body(ApiResponse.ok(message, response));
    }

    @GetMapping("/bookings/{bookingId}/payments")
    public ApiResponse<List<PaymentResponse>> listPublicBookingPayments(
            @PathVariable UUID bookingId,
            @RequestParam String holdToken
    ) {
        UUID authenticatedUserId = SecurityUtils.getOptionalCurrentPrincipal()
                .map(UserPrincipal::getId)
                .orElse(null);

        return ApiResponse.ok(
                paymentInitService.listPublicBookingPayments(bookingId, holdToken, authenticatedUserId)
        );
    }

    @GetMapping("/bookings/{bookingId}/payment-status")
    public ApiResponse<BookingPaymentOverviewResponse> getPublicPaymentStatus(
            @PathVariable UUID bookingId,
            @RequestParam String holdToken
    ) {
        UUID authenticatedUserId = SecurityUtils.getOptionalCurrentPrincipal()
                .map(UserPrincipal::getId)
                .orElse(null);

        return ApiResponse.ok(
                reconciliationService.getPublicPaymentStatus(bookingId, holdToken, authenticatedUserId)
        );
    }
}
