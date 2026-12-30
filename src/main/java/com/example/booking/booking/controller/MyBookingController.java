package com.example.booking.booking.controller;

import com.example.booking.booking.dto.CancelPublicBookingRequest;
import com.example.booking.booking.dto.CustomerBookingDetailResponse;
import com.example.booking.booking.dto.CustomerBookingListResponse;
import com.example.booking.booking.service.CustomerBookingService;
import com.example.booking.common.api.ApiResponse;
import com.example.booking.security.SecurityUtils;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/**
 * API lịch sử đặt chỗ cá nhân dành cho tài khoản đã đăng nhập ({@code /lich-cua-toi}).
 */
@RestController
@RequestMapping("/api/v1/my/bookings")
@RequiredArgsConstructor
public class MyBookingController {

    private final CustomerBookingService customerBookingService;

    @GetMapping
    public ResponseEntity<ApiResponse<CustomerBookingListResponse>> listMyBookings(
            @RequestParam(defaultValue = "all") String tab,
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size
    ) {
        UUID currentUserId = SecurityUtils.getCurrentUserId();
        return ResponseEntity.ok(ApiResponse.ok(
                customerBookingService.listMyBookings(currentUserId, tab, q, page, size)
        ));
    }

    @GetMapping("/{bookingId}")
    public ResponseEntity<ApiResponse<CustomerBookingDetailResponse>> getMyBookingDetail(
            @PathVariable UUID bookingId
    ) {
        UUID currentUserId = SecurityUtils.getCurrentUserId();
        return ResponseEntity.ok(ApiResponse.ok(
                customerBookingService.getMyBookingDetail(currentUserId, bookingId)
        ));
    }

    @PostMapping("/{bookingId}/cancel")
    public ResponseEntity<ApiResponse<CustomerBookingDetailResponse>> cancelMyBooking(
            @PathVariable UUID bookingId,
            @Valid @RequestBody(required = false) CancelPublicBookingRequest request
    ) {
        UUID currentUserId = SecurityUtils.getCurrentUserId();
        return ResponseEntity.ok(ApiResponse.ok(
                "Đã hủy đơn đặt chỗ thành công",
                customerBookingService.cancelMyBooking(currentUserId, bookingId, request)
        ));
    }
}
