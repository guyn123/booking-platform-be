package com.example.booking.resource.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.Map;
import java.util.UUID;

public record UpdateResourceRequest(
        @NotNull(message = "Loại tài nguyên không được để trống")
        UUID resourceTypeId,

        @NotBlank(message = "Tên tài nguyên không được để trống")
        @Size(max = 120, message = "Tên tài nguyên tối đa 120 ký tự")
        String name,

        @Size(max = 2000, message = "Mô tả tối đa 2000 ký tự")
        String description,

        @Positive(message = "Sức chứa phải lớn hơn 0")
        Integer capacity,

        Map<String, Object> attributes,

        Boolean active,

        Integer sortOrder,

        Long version
) {
}
