package com.example.booking.customerflag.controller;

import com.example.booking.common.api.ApiResponse;
import com.example.booking.customerflag.dto.CreateCustomerFlagRequest;
import com.example.booking.customerflag.dto.CustomerFlagResponse;
import com.example.booking.customerflag.dto.UpdateCustomerFlagRequest;
import com.example.booking.customerflag.entity.enums.CustomerFlagAction;
import com.example.booking.customerflag.service.CustomerFlagService;
import com.example.booking.security.SecurityUtils;
import com.example.booking.security.UserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/**
 * REST API quản lý danh sách cờ khách hàng ({@code REQUIRE_DEPOSIT} / {@code BLOCK})
 * cô lập theo {@code tenant_id} cho chủ cơ sở (OWNER) và nhân viên (STAFF).
 */
@RestController
@RequestMapping("/api/v1/manage/customer-flags")
@PreAuthorize("hasAnyRole('OWNER', 'STAFF')")
@RequiredArgsConstructor
public class CustomerFlagController {

    private final CustomerFlagService customerFlagService;

    @GetMapping
    public ApiResponse<List<CustomerFlagResponse>> listFlags(
            @RequestParam(required = false) CustomerFlagAction action,
            @RequestParam(required = false) String q
    ) {
        return ApiResponse.ok(
                customerFlagService.listFlags(SecurityUtils.getCurrentTenantId(), action, q)
        );
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<CustomerFlagResponse> createFlag(@Valid @RequestBody CreateCustomerFlagRequest request) {
        UserPrincipal principal = SecurityUtils.getCurrentPrincipal();
        CustomerFlagResponse created = customerFlagService.createFlag(
                principal.getTenantId(),
                principal.getId(),
                request
        );
        return ApiResponse.ok("Đã gắn cờ khách hàng thành công", created);
    }

    @PutMapping("/{flagId}")
    public ApiResponse<CustomerFlagResponse> updateFlag(
            @PathVariable UUID flagId,
            @Valid @RequestBody UpdateCustomerFlagRequest request
    ) {
        CustomerFlagResponse updated = customerFlagService.updateFlag(
                SecurityUtils.getCurrentTenantId(),
                flagId,
                request
        );
        return ApiResponse.ok("Đã cập nhật cờ khách hàng thành công", updated);
    }

    @DeleteMapping("/{flagId}")
    public ApiResponse<Void> deleteFlag(@PathVariable UUID flagId) {
        customerFlagService.deleteFlag(SecurityUtils.getCurrentTenantId(), flagId);
        return ApiResponse.ok("Đã gỡ cờ khách hàng thành công", null);
    }
}
