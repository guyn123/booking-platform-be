package com.example.booking.admin.controller;

import com.example.booking.admin.dto.*;
import com.example.booking.admin.service.AdminTenantService;
import com.example.booking.common.api.ApiResponse;
import com.example.booking.tenant.entity.enums.TenantStatus;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/**
 * Quản trị tổ chức ({@code tenant}) — duyệt, tạm ngưng và gán gói dịch vụ dành riêng cho {@code SUPER_ADMIN}.
 */
@RestController
@RequestMapping("/api/v1/admin/tenants")
@PreAuthorize("hasRole('SUPER_ADMIN')")
@RequiredArgsConstructor
public class AdminTenantController {

    private final AdminTenantService adminTenantService;

    @GetMapping
    public ApiResponse<AdminPageResponse<AdminTenantSummaryResponse>> listTenants(
            @RequestParam(required = false) TenantStatus status,
            @RequestParam(required = false) String planCode,
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return ApiResponse.ok(adminTenantService.listTenants(status, planCode, q, page, size));
    }

    @GetMapping("/{tenantId}")
    public ApiResponse<AdminTenantDetailResponse> getTenantDetail(@PathVariable UUID tenantId) {
        return ApiResponse.ok(adminTenantService.getTenantDetail(tenantId));
    }

    @PatchMapping("/{tenantId}/status")
    public ApiResponse<AdminTenantSummaryResponse> updateTenantStatus(
            @PathVariable UUID tenantId,
            @Valid @RequestBody UpdateTenantStatusRequest request
    ) {
        return ApiResponse.ok(
                "Cập nhật trạng thái tổ chức thành công",
                adminTenantService.updateTenantStatus(tenantId, request)
        );
    }

    @PatchMapping("/{tenantId}/plan")
    public ApiResponse<AdminTenantSummaryResponse> updateTenantPlan(
            @PathVariable UUID tenantId,
            @Valid @RequestBody UpdateTenantPlanRequest request
    ) {
        return ApiResponse.ok(
                "Cập nhật gói dịch vụ của tổ chức thành công",
                adminTenantService.updateTenantPlan(tenantId, request)
        );
    }
}
