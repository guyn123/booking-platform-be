package com.example.booking.report.controller;

import com.example.booking.common.api.ApiResponse;
import com.example.booking.report.dto.OwnerPlanOverviewResponse;
import com.example.booking.report.dto.OwnerReportOverviewResponse;
import com.example.booking.report.service.OwnerReportService;
import com.example.booking.security.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.UUID;

/**
 * API thống kê doanh thu, tỷ lệ lấp đầy sân và thông tin gói dịch vụ ({@code has_reports}) dành riêng cho {@code OWNER}.
 */
@RestController
@RequestMapping("/api/v1/owner/reports")
@PreAuthorize("hasRole('OWNER')")
@RequiredArgsConstructor
public class OwnerReportController {

    private final OwnerReportService ownerReportService;

    @GetMapping("/plans")
    public ResponseEntity<ApiResponse<OwnerPlanOverviewResponse>> getPlanOverview() {
        return ResponseEntity.ok(ApiResponse.ok(
                ownerReportService.getPlanOverview(SecurityUtils.getCurrentTenantId())
        ));
    }

    @GetMapping("/overview")
    public ResponseEntity<ApiResponse<OwnerReportOverviewResponse>> getReportOverview(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) UUID venueId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                ownerReportService.getReportOverview(
                        SecurityUtils.getCurrentTenantId(),
                        from,
                        to,
                        venueId
                )
        ));
    }
}
