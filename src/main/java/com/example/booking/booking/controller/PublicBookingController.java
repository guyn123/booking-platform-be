package com.example.booking.booking.controller;

import com.example.booking.booking.dto.*;
import com.example.booking.booking.service.BookingConfirmManageService;
import com.example.booking.booking.service.BookingHoldService;
import com.example.booking.common.api.ApiResponse;
import com.example.booking.security.SecurityUtils;
import com.example.booking.security.UserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/public/bookings")
@RequiredArgsConstructor
public class PublicBookingController {

    private final BookingHoldService bookingHoldService;
    private final BookingConfirmManageService bookingConfirmManageService;

    @PostMapping("/hold")
    public ResponseEntity<ApiResponse<BookingHoldResponse>> createHold(
            @Valid @RequestBody CreateBookingHoldRequest request
    ) {
        UUID authenticatedUserId = SecurityUtils.getOptionalCurrentPrincipal()
                .map(UserPrincipal::getId)
                .orElse(null);

        BookingHoldResponse response = bookingHoldService.createHold(request, authenticatedUserId);
        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Đã giữ chỗ tạm thời thành công", response));
    }

    @PostMapping("/{bookingId}/confirm")
    public ResponseEntity<ApiResponse<BookingConfirmResponse>> confirmBooking(
            @PathVariable UUID bookingId,
            @Valid @RequestBody ConfirmBookingRequest request
    ) {
        UUID authenticatedUserId = SecurityUtils.getOptionalCurrentPrincipal()
                .map(UserPrincipal::getId)
                .orElse(null);

        BookingConfirmResponse response = bookingConfirmManageService.confirmBooking(
                bookingId, request, authenticatedUserId
        );
        return ResponseEntity.ok(ApiResponse.ok("Xác nhận đặt chỗ thành công", response));
    }

    @PostMapping("/{bookingId}/claim-ticket")
    public ResponseEntity<ApiResponse<BookingConfirmResponse>> claimConfirmedTicket(
            @PathVariable UUID bookingId,
            @Valid @RequestBody ReleaseBookingHoldRequest request
    ) {
        UUID authenticatedUserId = SecurityUtils.getOptionalCurrentPrincipal()
                .map(UserPrincipal::getId)
                .orElse(null);

        BookingConfirmResponse response = bookingConfirmManageService.claimConfirmedTicket(
                bookingId, request.holdToken(), authenticatedUserId
        );
        return ResponseEntity.ok(ApiResponse.ok("Nhận vé đặt chỗ thành công", response));
    }

    @PostMapping("/{bookingId}/release")
    public ResponseEntity<ApiResponse<Void>> releaseHold(
            @PathVariable UUID bookingId,
            @Valid @RequestBody ReleaseBookingHoldRequest request
    ) {
        UUID authenticatedUserId = SecurityUtils.getOptionalCurrentPrincipal()
                .map(UserPrincipal::getId)
                .orElse(null);

        bookingConfirmManageService.releaseHold(bookingId, request.holdToken(), authenticatedUserId);
        return ResponseEntity.ok(ApiResponse.ok("Đã hủy phiên giữ chỗ tạm", null));
    }

    @GetMapping("/manage/{manageToken}")
    public ResponseEntity<ApiResponse<PublicBookingDetailResponse>> getByManageToken(
            @PathVariable String manageToken
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                bookingConfirmManageService.getByManageToken(manageToken)
        ));
    }

    @PostMapping("/manage/{manageToken}/cancel")
    public ResponseEntity<ApiResponse<PublicBookingDetailResponse>> cancelByManageToken(
            @PathVariable String manageToken,
            @Valid @RequestBody(required = false) CancelPublicBookingRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Đã hủy đơn đặt chỗ thành công",
                bookingConfirmManageService.cancelByManageToken(manageToken, request)
        ));
    }
}
