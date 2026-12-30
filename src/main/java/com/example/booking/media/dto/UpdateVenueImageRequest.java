package com.example.booking.media.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/**
 * Yêu cầu cập nhật mô tả ({@code altText}), gán/bỏ gán sân ({@code resourceId}) hoặc thứ tự hiển thị của hình ảnh.
 */
public record UpdateVenueImageRequest(
        @Size(max = 200, message = "Mô tả ảnh tối đa 200 ký tự")
        String altText,

        UUID resourceId,

        Boolean clearResourceId,

        @Min(value = 0, message = "Thứ tự hiển thị phải >= 0")
        Integer sortOrder
) {
}
