package com.example.booking.admin.controller;

import com.example.booking.admin.dto.AdminOverviewResponse;
import com.example.booking.admin.service.AdminOverviewService;
import com.example.booking.common.api.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Thống kê tổng quan toàn nền tảng dành riêng cho {@code SUPER_ADMIN}.
 */
@RestController
@RequestMapping("/api/v1/admin/overview")
@PreAuthorize("hasRole('SUPER_ADMIN')")
@RequiredArgsConstructor
public class AdminOverviewController {

    private final AdminOverviewService adminOverviewService;

    @GetMapping
    public ApiResponse<AdminOverviewResponse> getOverview() {
        return ApiResponse.ok(adminOverviewService.getOverview());
    }
}
