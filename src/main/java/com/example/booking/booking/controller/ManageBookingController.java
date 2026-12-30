package com.example.booking.booking.controller;

import com.example.booking.booking.dto.*;
import com.example.booking.booking.service.ManageBookingService;
import com.example.booking.common.api.ApiResponse;
import com.example.booking.security.SecurityUtils;
import com.example.booking.security.UserPrincipal;
import com.example.booking.venue.dto.VenueResponse;
import com.example.booking.venue.service.VenueService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * REST API vận hành lịch đặt chỗ hằng ngày dành cho chủ cơ sở (OWNER) và nhân viên (STAFF).
 */
@RestController
@RequestMapping("/api/v1/manage")
@PreAuthorize("hasAnyRole('OWNER', 'STAFF')")
@RequiredArgsConstructor
public class ManageBookingController {

    private final ManageBookingService manageBookingService;
    private final VenueService venueService;

    @GetMapping("/venues")
    public ApiResponse<List<VenueResponse>> listManageableVenues() {
        return ApiResponse.ok(venueService.listMyVenues(SecurityUtils.getCurrentTenantId()));
    }

    @GetMapping("/venues/{venueId}/schedule")
    public ApiResponse<ManageVenueScheduleResponse> getDailySchedule(
            @PathVariable UUID venueId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(defaultValue = "false") boolean includeCancelled
    ) {
        ManageVenueScheduleResponse schedule = manageBookingService.getDailySchedule(
                SecurityUtils.getCurrentTenantId(),
                venueId,
                date,
                includeCancelled
        );
        return ApiResponse.ok(schedule);
    }

    @PostMapping("/venues/{venueId}/bookings")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<ManageBookingItemResponse> createStaffBooking(
            @PathVariable UUID venueId,
            @Valid @RequestBody CreateStaffBookingRequest request
    ) {
        UserPrincipal principal = SecurityUtils.getCurrentPrincipal();
        ManageBookingItemResponse created = manageBookingService.createStaffBooking(
                principal.getTenantId(),
                principal.getId(),
                principal.getRole(),
                venueId,
                request
        );
        return ApiResponse.ok("Tạo đơn đặt chỗ tại quầy thành công", created);
    }

    @GetMapping("/bookings/lookup")
    public ApiResponse<ManageBookingItemResponse> lookupByCode(@RequestParam String code) {
        ManageBookingItemResponse found = manageBookingService.lookupByCode(
                SecurityUtils.getCurrentTenantId(),
                code
        );
        return ApiResponse.ok(found);
    }

    @PostMapping("/bookings/{bookingId}/check-in")
    public ApiResponse<ManageBookingItemResponse> checkInById(@PathVariable UUID bookingId) {
        UserPrincipal principal = SecurityUtils.getCurrentPrincipal();
        ManageBookingItemResponse updated = manageBookingService.checkInById(
                principal.getTenantId(),
                principal.getId(),
                principal.getRole(),
                bookingId
        );
        return ApiResponse.ok("Check-in đơn đặt chỗ thành công", updated);
    }

    @PostMapping("/bookings/check-in-by-code")
    public ApiResponse<ManageBookingItemResponse> checkInByCode(
            @Valid @RequestBody CheckInByCodeRequest request
    ) {
        UserPrincipal principal = SecurityUtils.getCurrentPrincipal();
        ManageBookingItemResponse updated = manageBookingService.checkInByCode(
                principal.getTenantId(),
                principal.getId(),
                principal.getRole(),
                request.code()
        );
        return ApiResponse.ok("Check-in đơn đặt chỗ thành công", updated);
    }

    @PostMapping("/bookings/{bookingId}/complete")
    public ApiResponse<ManageBookingItemResponse> completeBooking(@PathVariable UUID bookingId) {
        UserPrincipal principal = SecurityUtils.getCurrentPrincipal();
        ManageBookingItemResponse updated = manageBookingService.completeBooking(
                principal.getTenantId(),
                principal.getId(),
                principal.getRole(),
                bookingId
        );
        return ApiResponse.ok("Hoàn thành đơn đặt chỗ thành công", updated);
    }

    @PostMapping("/bookings/{bookingId}/cancel")
    public ApiResponse<ManageBookingItemResponse> cancelBooking(
            @PathVariable UUID bookingId,
            @Valid @RequestBody(required = false) ManageCancelBookingRequest request
    ) {
        UserPrincipal principal = SecurityUtils.getCurrentPrincipal();
        ManageBookingItemResponse updated = manageBookingService.cancelBooking(
                principal.getTenantId(),
                principal.getId(),
                principal.getRole(),
                bookingId,
                request
        );
        return ApiResponse.ok("Đã hủy đơn đặt chỗ thành công", updated);
    }

    @PostMapping("/bookings/{bookingId}/no-show")
    public ApiResponse<ManageBookingItemResponse> markNoShow(
            @PathVariable UUID bookingId,
            @Valid @RequestBody(required = false) MarkNoShowRequest request
    ) {
        UserPrincipal principal = SecurityUtils.getCurrentPrincipal();
        ManageBookingItemResponse updated = manageBookingService.markNoShow(
                principal.getTenantId(),
                principal.getId(),
                principal.getRole(),
                bookingId,
                request
        );
        return ApiResponse.ok("Đã đánh dấu khách không đến (NO_SHOW)", updated);
    }
}
