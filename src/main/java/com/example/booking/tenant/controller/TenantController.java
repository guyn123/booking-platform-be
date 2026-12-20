package com.example.booking.tenant.controller;

import com.example.booking.common.api.ApiResponse;
import com.example.booking.security.SecurityUtils;
import com.example.booking.tenant.dto.CreateTenantRequest;
import com.example.booking.tenant.dto.TenantResponse;
import com.example.booking.tenant.dto.UpdateTenantRequest;
import com.example.booking.tenant.service.TenantService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/**
 * REST API cho chủ cơ sở khởi tạo và quản lý Tenant của mình.
 */
@RestController
@RequestMapping("/api/v1/owner/tenant")
@RequiredArgsConstructor
public class TenantController {

    private final TenantService tenantService;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('CUSTOMER', 'OWNER')")
    public ApiResponse<TenantResponse> createMyTenant(@Valid @RequestBody CreateTenantRequest request) {
        TenantResponse created = tenantService.createMyTenant(SecurityUtils.getCurrentUserId(), request);
        return ApiResponse.ok("Khởi tạo tổ chức thành công", created);
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('OWNER', 'STAFF')")
    public ApiResponse<TenantResponse> getMyTenant() {
        return ApiResponse.ok(tenantService.getMyTenant(SecurityUtils.getCurrentTenantId()));
    }

    @PutMapping
    @PreAuthorize("hasRole('OWNER')")
    public ApiResponse<TenantResponse> updateMyTenant(@Valid @RequestBody UpdateTenantRequest request) {
        TenantResponse updated = tenantService.updateMyTenant(SecurityUtils.getCurrentTenantId(), request);
        return ApiResponse.ok("Cập nhật tổ chức thành công", updated);
    }
}
