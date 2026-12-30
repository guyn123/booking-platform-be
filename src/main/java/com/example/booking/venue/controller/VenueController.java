package com.example.booking.venue.controller;

import com.example.booking.common.api.ApiResponse;
import com.example.booking.security.SecurityUtils;
import com.example.booking.venue.dto.*;
import com.example.booking.venue.service.VenueService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/**
 * REST API cho chủ cơ sở (OWNER) quản lý cơ sở và giờ mở cửa trong phạm vi tenant của mình.
 */
@RestController
@RequestMapping("/api/v1/owner/venues")
@PreAuthorize("hasRole('OWNER')")
@RequiredArgsConstructor
public class VenueController {

    private final VenueService venueService;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<VenueResponse> createVenue(@Valid @RequestBody CreateVenueRequest request) {
        VenueResponse created = venueService.createVenue(SecurityUtils.getCurrentTenantId(), request);
        return ApiResponse.ok("Tạo cơ sở thành công", created);
    }

    @GetMapping
    public ApiResponse<List<VenueResponse>> listMyVenues() {
        return ApiResponse.ok(venueService.listMyVenues(SecurityUtils.getCurrentTenantId()));
    }

    @GetMapping("/check-slug")
    public ApiResponse<SlugCheckResponse> checkSlug(
            @RequestParam String slug,
            @RequestParam(required = false) UUID excludeVenueId
    ) {
        return ApiResponse.ok(venueService.checkSlug(slug, excludeVenueId));
    }

    @GetMapping("/{venueId}")
    public ApiResponse<VenueResponse> getMyVenue(@PathVariable UUID venueId) {
        return ApiResponse.ok(venueService.getMyVenue(SecurityUtils.getCurrentTenantId(), venueId));
    }

    @PutMapping("/{venueId}")
    public ApiResponse<VenueResponse> updateVenue(
            @PathVariable UUID venueId,
            @Valid @RequestBody UpdateVenueRequest request
    ) {
        VenueResponse updated = venueService.updateVenue(SecurityUtils.getCurrentTenantId(), venueId, request);
        return ApiResponse.ok("Cập nhật cơ sở thành công", updated);
    }

    @DeleteMapping("/{venueId}")
    public ApiResponse<Void> deleteVenue(@PathVariable UUID venueId) {
        venueService.deleteVenue(SecurityUtils.getCurrentTenantId(), venueId);
        return ApiResponse.ok("Xóa cơ sở thành công", null);
    }

    @GetMapping("/{venueId}/opening-hours")
    public ApiResponse<List<OpeningHoursResponse>> getOpeningHours(@PathVariable UUID venueId) {
        return ApiResponse.ok(venueService.getOpeningHours(SecurityUtils.getCurrentTenantId(), venueId));
    }

    @PutMapping("/{venueId}/opening-hours")
    public ApiResponse<List<OpeningHoursResponse>> replaceOpeningHours(
            @PathVariable UUID venueId,
            @Valid @RequestBody UpdateOpeningHoursRequest request
    ) {
        List<OpeningHoursResponse> hours = venueService.replaceOpeningHours(
                SecurityUtils.getCurrentTenantId(), venueId, request
        );
        return ApiResponse.ok("Cập nhật giờ mở cửa thành công", hours);
    }

    @GetMapping("/{venueId}/bank-account")
    public ApiResponse<VenueBankAccountResponse> getBankAccount(@PathVariable UUID venueId) {
        return ApiResponse.ok(venueService.getBankAccount(SecurityUtils.getCurrentTenantId(), venueId));
    }

    @PutMapping("/{venueId}/bank-account")
    public ApiResponse<VenueBankAccountResponse> updateBankAccount(
            @PathVariable UUID venueId,
            @Valid @RequestBody UpdateVenueBankAccountRequest request
    ) {
        VenueBankAccountResponse updated = venueService.updateBankAccount(
                SecurityUtils.getCurrentTenantId(), venueId, request
        );
        return ApiResponse.ok("Cập nhật tài khoản ngân hàng thành công", updated);
    }

    @DeleteMapping("/{venueId}/bank-account")
    public ApiResponse<VenueBankAccountResponse> clearBankAccount(@PathVariable UUID venueId) {
        VenueBankAccountResponse cleared = venueService.clearBankAccount(
                SecurityUtils.getCurrentTenantId(), venueId
        );
        return ApiResponse.ok("Đã gỡ cấu hình tài khoản ngân hàng", cleared);
    }
}
