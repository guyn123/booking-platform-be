package com.example.booking.policy.controller;

import com.example.booking.common.api.ApiResponse;
import com.example.booking.policy.dto.BookingPolicyResponse;
import com.example.booking.policy.dto.UpsertBookingPolicyRequest;
import com.example.booking.policy.service.BookingPolicyService;
import com.example.booking.security.SecurityUtils;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/**
 * REST API quản lý chính sách đặt chỗ theo cơ sở và loại tài nguyên cho Chủ cơ sở (OWNER).
 */
@RestController
@RequestMapping("/api/v1/owner/venues/{venueId}/policies")
@PreAuthorize("hasRole('OWNER')")
@RequiredArgsConstructor
public class BookingPolicyController {

    private final BookingPolicyService bookingPolicyService;

    @GetMapping
    public ApiResponse<List<BookingPolicyResponse>> listPolicies(@PathVariable UUID venueId) {
        return ApiResponse.ok(bookingPolicyService.listPolicies(SecurityUtils.getCurrentTenantId(), venueId));
    }

    @GetMapping("/{resourceTypeId}")
    public ApiResponse<BookingPolicyResponse> getPolicy(
            @PathVariable UUID venueId,
            @PathVariable UUID resourceTypeId
    ) {
        return ApiResponse.ok(bookingPolicyService.getPolicy(
                SecurityUtils.getCurrentTenantId(), venueId, resourceTypeId
        ));
    }

    @PutMapping("/{resourceTypeId}")
    public ApiResponse<BookingPolicyResponse> upsertPolicy(
            @PathVariable UUID venueId,
            @PathVariable UUID resourceTypeId,
            @Valid @RequestBody UpsertBookingPolicyRequest request
    ) {
        BookingPolicyResponse saved = bookingPolicyService.upsertPolicy(
                SecurityUtils.getCurrentTenantId(), venueId, resourceTypeId, request
        );
        return ApiResponse.ok("Lưu chính sách đặt chỗ thành công", saved);
    }

    @DeleteMapping("/{resourceTypeId}")
    public ApiResponse<Void> deletePolicy(
            @PathVariable UUID venueId,
            @PathVariable UUID resourceTypeId
    ) {
        bookingPolicyService.deletePolicy(SecurityUtils.getCurrentTenantId(), venueId, resourceTypeId);
        return ApiResponse.ok("Xóa chính sách đặt chỗ thành công", null);
    }
}
