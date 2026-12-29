package com.example.booking.booking.controller;

import com.example.booking.booking.dto.BookingHoldResponse;
import com.example.booking.booking.dto.CreateBookingHoldRequest;
import com.example.booking.booking.service.BookingHoldService;
import com.example.booking.common.api.ApiResponse;
import com.example.booking.security.SecurityUtils;
import com.example.booking.security.UserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/public/bookings")
@RequiredArgsConstructor
public class PublicBookingController {

    private final BookingHoldService bookingHoldService;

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
}
