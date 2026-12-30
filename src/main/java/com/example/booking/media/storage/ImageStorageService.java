package com.example.booking.media.storage;

import java.util.Optional;
import java.util.UUID;

/**
 * Cổng trừu tượng lưu trữ file hình ảnh.
 * Mặc định sử dụng {@link LocalDiskImageStorageService}; khi chuyển lên Cloud (Cloudinary / R2 / S3)
 * chỉ cần triển khai adapter mới cho interface này mà không phải thay đổi CSDL, Controller hay Frontend.
 */
public interface ImageStorageService {

    void store(String storageKey, byte[] content, String contentType);

    Optional<byte[]> load(String storageKey);

    void delete(String storageKey);

    String resolvePublicUrl(UUID imageId, String storageKey);
}
