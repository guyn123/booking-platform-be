package com.example.booking.admin.controller;

import com.example.booking.admin.dto.AdminPlanResponse;
import com.example.booking.admin.dto.CreateAdminPlanRequest;
import com.example.booking.admin.dto.UpdateAdminPlanRequest;
import com.example.booking.admin.service.AdminPlanService;
import com.example.booking.common.api.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Quản lý gói dịch vụ SaaS ({@code plan}) dành riêng cho {@code SUPER_ADMIN}.
 */
@RestController
@RequestMapping("/api/v1/admin/plans")
@PreAuthorize("hasRole('SUPER_ADMIN')")
@RequiredArgsConstructor
public class AdminPlanController {

    private final AdminPlanService adminPlanService;

    @GetMapping
    public ApiResponse<List<AdminPlanResponse>> listPlans() {
        return ApiResponse.ok(adminPlanService.listPlans());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<AdminPlanResponse> createPlan(@Valid @RequestBody CreateAdminPlanRequest request) {
        return ApiResponse.ok("Tạo gói dịch vụ thành công", adminPlanService.createPlan(request));
    }

    @PutMapping("/{code}")
    public ApiResponse<AdminPlanResponse> updatePlan(
            @PathVariable String code,
            @Valid @RequestBody UpdateAdminPlanRequest request
    ) {
        return ApiResponse.ok("Cập nhật gói dịch vụ thành công", adminPlanService.updatePlan(code, request));
    }
}
