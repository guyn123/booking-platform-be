package com.example.booking.admin.controller;

import com.example.booking.admin.dto.AdminResourceTypeResponse;
import com.example.booking.admin.dto.UpsertSystemResourceTypeRequest;
import com.example.booking.admin.service.AdminResourceTypeService;
import com.example.booking.common.api.ApiResponse;
import com.example.booking.resource.entity.enums.ResourceCategory;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/**
 * Quản trị danh mục loại tài nguyên chuẩn cấp hệ thống ({@code tenant_id IS NULL}) dành riêng cho {@code SUPER_ADMIN}.
 */
@RestController
@RequestMapping("/api/v1/admin/resource-types")
@PreAuthorize("hasRole('SUPER_ADMIN')")
@RequiredArgsConstructor
public class AdminResourceTypeController {

    private final AdminResourceTypeService adminResourceTypeService;

    @GetMapping
    public ApiResponse<List<AdminResourceTypeResponse>> listSystemResourceTypes(
            @RequestParam(required = false) ResourceCategory category,
            @RequestParam(defaultValue = "true") boolean includeInactive
    ) {
        return ApiResponse.ok(adminResourceTypeService.listSystemResourceTypes(category, includeInactive));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<AdminResourceTypeResponse> createSystemResourceType(
            @Valid @RequestBody UpsertSystemResourceTypeRequest request
    ) {
        return ApiResponse.ok(
                "Tạo loại tài nguyên hệ thống thành công",
                adminResourceTypeService.createSystemResourceType(request)
        );
    }

    @PutMapping("/{id}")
    public ApiResponse<AdminResourceTypeResponse> updateSystemResourceType(
            @PathVariable UUID id,
            @Valid @RequestBody UpsertSystemResourceTypeRequest request
    ) {
        return ApiResponse.ok(
                "Cập nhật loại tài nguyên hệ thống thành công",
                adminResourceTypeService.updateSystemResourceType(id, request)
        );
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> deleteSystemResourceType(@PathVariable UUID id) {
        adminResourceTypeService.deleteSystemResourceType(id);
        return ApiResponse.ok("Xóa loại tài nguyên hệ thống thành công", null);
    }
}
