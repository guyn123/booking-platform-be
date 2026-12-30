package com.example.booking.media.dto;

import jakarta.validation.constraints.NotEmpty;

import java.util.List;
import java.util.UUID;

/**
 * Yêu cầu sắp xếp lại thứ tự hiển thị của danh sách hình ảnh trong một cơ sở (ảnh đầu tiên là ảnh bìa).
 */
public record ReorderVenueImagesRequest(
        @NotEmpty(message = "Danh sách mã hình ảnh cần sắp xếp không được để trống")
        List<UUID> imageIds
) {
}
