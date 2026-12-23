package com.example.booking.resource.controller;

import com.example.booking.common.api.ApiResponse;
import com.example.booking.resource.dto.CreateResourceTypeRequest;
import com.example.booking.resource.dto.ResourceTypeResponse;
import com.example.booking.resource.dto.UpdateResourceTypeRequest;
import com.example.booking.resource.entity.enums.ResourceCategory;
import com.example.booking.resource.service.ResourceTypeService;
import com.example.booking.security.SecurityUtils;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/**
 * REST API danh mục loại tài nguyên (hệ thống & tùy chỉnh theo tenant) cho Chủ cơ sở (OWNER).
 */
@RestController
@RequestMapping("/api/v1/owner/resource-types")
@PreAuthorize("hasRole('OWNER')")
@RequiredArgsConstructor
public class ResourceTypeController {

    private final ResourceTypeService resourceTypeService;

    @GetMapping
    public ApiResponse<List<ResourceTypeResponse>> listAvailable(
            @RequestParam(required = false) ResourceCategory category,
            @RequestParam(defaultValue = "false") boolean includeInactive
    ) {
        return ApiResponse.ok(resourceTypeService.listAvailableForTenant(
                SecurityUtils.getCurrentTenantId(), category, includeInactive
        ));
    }

    @GetMapping("/{resourceTypeId}")
    public ApiResponse<ResourceTypeResponse> getById(@PathVariable UUID resourceTypeId) {
        return ApiResponse.ok(resourceTypeService.getAccessibleById(
                SecurityUtils.getCurrentTenantId(), resourceTypeId
        ));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<ResourceTypeResponse> createCustomType(
            @Valid @RequestBody CreateResourceTypeRequest request
    ) {
        ResourceTypeResponse created = resourceTypeService.createCustomType(
                SecurityUtils.getCurrentTenantId(), request
        );
        return ApiResponse.ok("Tạo loại tài nguyên thành công", created);
    }

    @PutMapping("/{resourceTypeId}")
    public ApiResponse<ResourceTypeResponse> updateCustomType(
            @PathVariable UUID resourceTypeId,
            @Valid @RequestBody UpdateResourceTypeRequest request
    ) {
        ResourceTypeResponse updated = resourceTypeService.updateCustomType(
                SecurityUtils.getCurrentTenantId(), resourceTypeId, request
        );
        return ApiResponse.ok("Cập nhật loại tài nguyên thành công", updated);
    }

    @DeleteMapping("/{resourceTypeId}")
    public ApiResponse<Void> deleteCustomType(@PathVariable UUID resourceTypeId) {
        resourceTypeService.deleteCustomType(SecurityUtils.getCurrentTenantId(), resourceTypeId);
        return ApiResponse.ok("Xóa loại tài nguyên thành công", null);
    }
}
