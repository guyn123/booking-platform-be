package com.example.booking.pricing.controller;

import com.example.booking.common.api.ApiResponse;
import com.example.booking.pricing.dto.*;
import com.example.booking.pricing.service.PricingRuleService;
import com.example.booking.security.SecurityUtils;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/**
 * REST API quản lý quy tắc giá và tính thử giá cho Chủ cơ sở (OWNER).
 */
@RestController
@RequestMapping("/api/v1/owner/venues/{venueId}/pricing-rules")
@PreAuthorize("hasRole('OWNER')")
@RequiredArgsConstructor
public class PricingRuleController {

    private final PricingRuleService pricingRuleService;

    @GetMapping
    public ApiResponse<List<PricingRuleResponse>> listRules(
            @PathVariable UUID venueId,
            @RequestParam(required = false) UUID resourceTypeId,
            @RequestParam(required = false) UUID resourceId,
            @RequestParam(defaultValue = "false") boolean activeOnly
    ) {
        return ApiResponse.ok(pricingRuleService.listRules(
                SecurityUtils.getCurrentTenantId(), venueId, resourceTypeId, resourceId, activeOnly
        ));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<PricingRuleResponse> createRule(
            @PathVariable UUID venueId,
            @Valid @RequestBody CreatePricingRuleRequest request
    ) {
        PricingRuleResponse created = pricingRuleService.createRule(
                SecurityUtils.getCurrentTenantId(), venueId, request
        );
        return ApiResponse.ok("Tạo quy tắc giá thành công", created);
    }

    @PutMapping("/{ruleId}")
    public ApiResponse<PricingRuleResponse> updateRule(
            @PathVariable UUID venueId,
            @PathVariable UUID ruleId,
            @Valid @RequestBody UpdatePricingRuleRequest request
    ) {
        PricingRuleResponse updated = pricingRuleService.updateRule(
                SecurityUtils.getCurrentTenantId(), venueId, ruleId, request
        );
        return ApiResponse.ok("Cập nhật quy tắc giá thành công", updated);
    }

    @DeleteMapping("/{ruleId}")
    public ApiResponse<Void> deleteRule(
            @PathVariable UUID venueId,
            @PathVariable UUID ruleId
    ) {
        pricingRuleService.deleteRule(SecurityUtils.getCurrentTenantId(), venueId, ruleId);
        return ApiResponse.ok("Xóa quy tắc giá thành công", null);
    }

    @PostMapping("/preview")
    public ApiResponse<PriceCalculationResult> previewPrice(
            @PathVariable UUID venueId,
            @Valid @RequestBody PricePreviewRequest request
    ) {
        PriceCalculationResult result = pricingRuleService.previewPrice(
                SecurityUtils.getCurrentTenantId(), venueId, request
        );
        return ApiResponse.ok(result);
    }
}
