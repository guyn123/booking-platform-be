package com.example.booking.admin.dto;

import com.example.booking.resource.entity.enums.ResourceCategory;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Map;

public record UpsertSystemResourceTypeRequest(
        @NotBlank(message = "Mã loại tài nguyên không được để trống")
        @Size(min = 2, max = 50, message = "Mã loại tài nguyên phải từ 2 đến 50 ký tự")
        String code,

        @NotBlank(message = "Tên loại tài nguyên không được để trống")
        @Size(max = 100, message = "Tên loại tài nguyên tối đa 100 ký tự")
        String name,

        @NotNull(message = "Danh mục không được để trống")
        ResourceCategory category,

        @Size(max = 80, message = "Tên biểu tượng tối đa 80 ký tự")
        String icon,

        Short slotMinutes,

        List<Map<String, Object>> attributeSchema,

        List<Map<String, Object>> filterSchema,

        @Size(max = 50, message = "Khóa chính sách tối đa 50 ký tự")
        String policyKey,

        Integer sortOrder,

        Boolean active
) {
}
