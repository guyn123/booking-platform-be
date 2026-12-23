package com.example.booking.resource.dto;

import com.example.booking.resource.entity.enums.ResourceCategory;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Map;

public record UpdateResourceTypeRequest(
        @NotBlank(message = "Mã loại tài nguyên không được để trống")
        @Size(min = 2, max = 50, message = "Mã loại tài nguyên phải từ 2 đến 50 ký tự")
        @Pattern(regexp = "^[A-Za-z0-9_]+$", message = "Mã loại tài nguyên chỉ gồm chữ cái, số và dấu gạch dưới")
        String code,

        @NotBlank(message = "Tên loại tài nguyên không được để trống")
        @Size(max = 120, message = "Tên loại tài nguyên tối đa 120 ký tự")
        String name,

        @NotNull(message = "Danh mục loại tài nguyên không được để trống")
        ResourceCategory category,

        @Size(max = 120, message = "Icon tối đa 120 ký tự")
        String icon,

        @NotNull(message = "Thời lượng khung giờ không được để trống")
        Short slotMinutes,

        List<Map<String, Object>> attributeSchema,

        List<Map<String, Object>> filterSchema,

        @Size(max = 60, message = "Khóa chính sách tối đa 60 ký tự")
        String policyKey,

        Integer sortOrder,

        Boolean active
) {
}
