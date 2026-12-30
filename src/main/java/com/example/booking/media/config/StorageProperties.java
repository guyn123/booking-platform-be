package com.example.booking.media.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Cấu hình lưu trữ hình ảnh cơ sở & sân/phòng.
 * Mặc định sử dụng {@code provider = local} (thư mục {@code uploads/}) cho môi trường localhost,
 * và sẵn sàng cắm thêm adapter Cloud Object Storage (Cloudinary / R2 / S3) mà không đổi API.
 */
@ConfigurationProperties(prefix = "app.storage")
public record StorageProperties(
        String provider,
        String localDir,
        long maxImageSizeBytes,
        int maxImagesPerVenue
) {
    public String resolvedProvider() {
        return provider == null || provider.isBlank() ? "local" : provider.trim().toLowerCase();
    }

    public String resolvedLocalDir() {
        return localDir == null || localDir.isBlank() ? "uploads" : localDir.trim();
    }

    public long resolvedMaxImageSizeBytes() {
        return maxImageSizeBytes > 0 ? maxImageSizeBytes : 5L * 1024L * 1024L;
    }

    public int resolvedMaxImagesPerVenue() {
        return maxImagesPerVenue > 0 ? maxImagesPerVenue : 30;
    }
}
