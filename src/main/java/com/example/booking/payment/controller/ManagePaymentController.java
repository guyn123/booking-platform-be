package com.example.booking.payment.controller;

import com.example.booking.auth.entity.enums.UserRole;
import com.example.booking.booking.entity.enums.BookingActorType;
import com.example.booking.common.api.ApiResponse;
import com.example.booking.payment.dto.CreateManagePaymentRequest;
import com.example.booking.payment.dto.PaymentResponse;
import com.example.booking.payment.service.PaymentInitService;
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
 * REST API cho chủ cơ sở (OWNER) và nhân viên (STAFF) xem và khởi tạo giao dịch thanh toán tại quầy.
 */
@RestController
@RequestMapping("/api/v1/manage/bookings/{bookingId}/payments")
@PreAuthorize("hasAnyRole('OWNER', 'STAFF')")
@RequiredArgsConstructor
public class ManagePaymentController {

    private final PaymentInitService paymentInitService;

    @GetMapping
    public ApiResponse<List<PaymentResponse>> listBookingPayments(@PathVariable UUID bookingId) {
        return ApiResponse.ok(
                paymentInitService.listManageBookingPayments(SecurityUtils.getCurrentTenantId(), bookingId)
        );
    }

    @PostMapping
    public ResponseEntity<ApiResponse<PaymentResponse>> initializeManagePayment(
            @PathVariable UUID bookingId,
            @Valid @RequestBody CreateManagePaymentRequest request
    ) {
        UserPrincipal principal = SecurityUtils.getCurrentPrincipal();
        BookingActorType actorType = principal.getRole() == UserRole.OWNER
                ? BookingActorType.OWNER
                : BookingActorType.STAFF;

        PaymentResponse response = paymentInitService.initializeManagePayment(
                principal.getTenantId(),
                principal.getId(),
                actorType,
                bookingId,
                request
        );
        HttpStatus status = response.reused() ? HttpStatus.OK : HttpStatus.CREATED;
        String message = response.reused()
                ? "Sử dụng lại giao dịch thanh toán đang chờ"
                : "Khởi tạo giao dịch thanh toán thành công";

        return ResponseEntity.status(status).body(ApiResponse.ok(message, response));
    }
}
