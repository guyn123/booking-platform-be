package com.example.booking.media.dto;

import com.example.booking.media.entity.VenueImage;

import java.time.Instant;
import java.util.UUID;

/**
 * Thông tin hình ảnh của cơ sở hoặc từng sân/phòng trả về cho cả quản trị và trang công khai.
 */
public record VenueImageResponse(
        UUID id,
        UUID venueId,
        UUID resourceId,
        String resourceName,
        String url,
        String contentType,
        int sizeBytes,
        String altText,
        int sortOrder,
        Instant createdAt
) {
    public static VenueImageResponse from(VenueImage entity, String resourceName, String publicUrl) {
        return new VenueImageResponse(
                entity.getId(),
                entity.getVenueId(),
                entity.getResourceId(),
                resourceName,
                publicUrl,
                entity.getContentType(),
                entity.getSizeBytes(),
                entity.getAltText(),
                entity.getSortOrder(),
                entity.getCreatedAt()
        );
    }
}
