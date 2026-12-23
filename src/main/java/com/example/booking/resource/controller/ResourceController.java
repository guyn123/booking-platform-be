package com.example.booking.resource.controller;

import com.example.booking.common.api.ApiResponse;
import com.example.booking.resource.dto.CreateResourceRequest;
import com.example.booking.resource.dto.ResourceResponse;
import com.example.booking.resource.dto.TenantResourceUsageResponse;
import com.example.booking.resource.dto.UpdateResourceRequest;
import com.example.booking.resource.service.ResourceService;
import com.example.booking.security.SecurityUtils;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/**
 * REST API quản lý tài nguyên (sân/phòng) theo cơ sở và hạn mức gói cho Chủ cơ sở (OWNER).
 */
@RestController
@RequestMapping("/api/v1/owner")
@PreAuthorize("hasRole('OWNER')")
@RequiredArgsConstructor
public class ResourceController {

    private final ResourceService resourceService;

    @GetMapping("/resources/usage")
    public ApiResponse<TenantResourceUsageResponse> getTenantResourceUsage() {
        return ApiResponse.ok(resourceService.getTenantResourceUsage(SecurityUtils.getCurrentTenantId()));
    }

    @GetMapping("/venues/{venueId}/resources")
    public ApiResponse<List<ResourceResponse>> listResources(
            @PathVariable UUID venueId,
            @RequestParam(required = false) UUID resourceTypeId,
            @RequestParam(defaultValue = "false") boolean activeOnly
    ) {
        return ApiResponse.ok(resourceService.listResources(
                SecurityUtils.getCurrentTenantId(), venueId, resourceTypeId, activeOnly
        ));
    }

    @GetMapping("/venues/{venueId}/resources/{resourceId}")
    public ApiResponse<ResourceResponse> getResource(
            @PathVariable UUID venueId,
            @PathVariable UUID resourceId
    ) {
        return ApiResponse.ok(resourceService.getResource(
                SecurityUtils.getCurrentTenantId(), venueId, resourceId
        ));
    }

    @PostMapping("/venues/{venueId}/resources")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<ResourceResponse> createResource(
            @PathVariable UUID venueId,
            @Valid @RequestBody CreateResourceRequest request
    ) {
        ResourceResponse created = resourceService.createResource(
                SecurityUtils.getCurrentTenantId(), venueId, request
        );
        return ApiResponse.ok("Tạo tài nguyên thành công", created);
    }

    @PutMapping("/venues/{venueId}/resources/{resourceId}")
    public ApiResponse<ResourceResponse> updateResource(
            @PathVariable UUID venueId,
            @PathVariable UUID resourceId,
            @Valid @RequestBody UpdateResourceRequest request
    ) {
        ResourceResponse updated = resourceService.updateResource(
                SecurityUtils.getCurrentTenantId(), venueId, resourceId, request
        );
        return ApiResponse.ok("Cập nhật tài nguyên thành công", updated);
    }

    @DeleteMapping("/venues/{venueId}/resources/{resourceId}")
    public ApiResponse<Void> deleteResource(
            @PathVariable UUID venueId,
            @PathVariable UUID resourceId
    ) {
        resourceService.deleteResource(SecurityUtils.getCurrentTenantId(), venueId, resourceId);
        return ApiResponse.ok("Xóa tài nguyên thành công", null);
    }
}
