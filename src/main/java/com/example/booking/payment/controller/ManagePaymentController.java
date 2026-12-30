package com.example.booking.payment.controller;

import com.example.booking.auth.entity.enums.UserRole;
import com.example.booking.booking.entity.enums.BookingActorType;
import com.example.booking.common.api.ApiResponse;
import com.example.booking.payment.dto.*;
import com.example.booking.payment.service.PaymentInitService;
import com.example.booking.payment.service.PaymentReconciliationService;
import com.example.booking.security.SecurityUtils;
import com.example.booking.security.UserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/**
 * REST API cho chủ cơ sở (OWNER) và nhân viên (STAFF) quản lý, xác nhận thu tiền và hoàn tiền tại quầy.
 */
@RestController
@RequestMapping("/api/v1/manage")
@PreAuthorize("hasAnyRole('OWNER', 'STAFF')")
@RequiredArgsConstructor
public class ManagePaymentController {

    private final PaymentInitService paymentInitService;
    private final PaymentReconciliationService reconciliationService;

    @GetMapping("/bookings/{bookingId}/payments")
    public ApiResponse<List<PaymentResponse>> listBookingPayments(@PathVariable UUID bookingId) {
        return ApiResponse.ok(
                paymentInitService.listManageBookingPayments(SecurityUtils.getCurrentTenantId(), bookingId)
        );
    }

    @GetMapping("/bookings/{bookingId}/payments/summary")
    public ApiResponse<BookingPaymentOverviewResponse> getBookingPaymentSummary(@PathVariable UUID bookingId) {
        return ApiResponse.ok(
                reconciliationService.getManagePaymentOverview(SecurityUtils.getCurrentTenantId(), bookingId)
        );
    }

    @PostMapping("/bookings/{bookingId}/payments")
    public ResponseEntity<ApiResponse<PaymentResponse>> initializeManagePayment(
            @PathVariable UUID bookingId,
            @Valid @RequestBody CreateManagePaymentRequest request
    ) {
        UserPrincipal principal = SecurityUtils.getCurrentPrincipal();
        PaymentResponse response = paymentInitService.initializeManagePayment(
                principal.getTenantId(),
                principal.getId(),
                toActorType(principal.getRole()),
                bookingId,
                request
        );
        HttpStatus status = response.reused() ? HttpStatus.OK : HttpStatus.CREATED;
        String message = response.reused()
                ? "Sử dụng lại giao dịch thanh toán đang chờ"
                : "Khởi tạo giao dịch thanh toán thành công";

        return ResponseEntity.status(status).body(ApiResponse.ok(message, response));
    }

    @PostMapping("/bookings/{bookingId}/payments/collect")
    public ResponseEntity<ApiResponse<PaymentActionResponse>> collectCounterPayment(
            @PathVariable UUID bookingId,
            @Valid @RequestBody CollectPaymentRequest request
    ) {
        UserPrincipal principal = SecurityUtils.getCurrentPrincipal();
        PaymentActionResponse result = reconciliationService.collectCounterPayment(
                principal.getTenantId(),
                principal.getId(),
                toActorType(principal.getRole()),
                bookingId,
                request
        );
        HttpStatus status = result.alreadyProcessed() ? HttpStatus.OK : HttpStatus.CREATED;
        String message = result.alreadyProcessed()
                ? "Giao dịch thanh toán này đã được ghi nhận trước đó"
                : "Ghi nhận thu tiền thành công";
        return ResponseEntity.status(status).body(ApiResponse.ok(message, result));
    }

    @PostMapping("/bookings/{bookingId}/payments/refund")
    public ResponseEntity<ApiResponse<PaymentActionResponse>> refundBookingPayment(
            @PathVariable UUID bookingId,
            @Valid @RequestBody RefundPaymentRequest request
    ) {
        UserPrincipal principal = SecurityUtils.getCurrentPrincipal();
        PaymentActionResponse result = reconciliationService.refundBookingPayment(
                principal.getTenantId(),
                principal.getId(),
                toActorType(principal.getRole()),
                bookingId,
                request
        );
        HttpStatus status = result.alreadyProcessed() ? HttpStatus.OK : HttpStatus.CREATED;
        String message = result.alreadyProcessed()
                ? "Giao dịch hoàn tiền này đã được ghi nhận trước đó"
                : "Ghi nhận hoàn tiền thành công";
        return ResponseEntity.status(status).body(ApiResponse.ok(message, result));
    }

    @PostMapping("/payments/{paymentId}/confirm")
    public ApiResponse<PaymentActionResponse> confirmPendingPayment(
            @PathVariable UUID paymentId,
            @Valid @RequestBody(required = false) ConfirmPaymentRequest request
    ) {
        UserPrincipal principal = SecurityUtils.getCurrentPrincipal();
        PaymentActionResponse result = reconciliationService.confirmPendingPayment(
                principal.getTenantId(),
                principal.getId(),
                toActorType(principal.getRole()),
                paymentId,
                request
        );
        String message = result.alreadyProcessed()
                ? "Giao dịch đã được xác nhận trước đó"
                : "Xác nhận đã nhận thanh toán thành công";
        return ApiResponse.ok(message, result);
    }

    @PostMapping("/payments/{paymentId}/cancel")
    public ApiResponse<PaymentActionResponse> cancelPendingPayment(
            @PathVariable UUID paymentId,
            @Valid @RequestBody(required = false) CancelPaymentRequest request
    ) {
        UserPrincipal principal = SecurityUtils.getCurrentPrincipal();
        PaymentActionResponse result = reconciliationService.cancelPendingPayment(
                principal.getTenantId(),
                principal.getId(),
                toActorType(principal.getRole()),
                paymentId,
                request
        );
        String message = result.alreadyProcessed()
                ? "Giao dịch đã được hủy trước đó"
                : "Đã hủy giao dịch chờ thanh toán";
        return ApiResponse.ok(message, result);
    }

    private static BookingActorType toActorType(UserRole role) {
        return role == UserRole.OWNER ? BookingActorType.OWNER : BookingActorType.STAFF;
    }
}
