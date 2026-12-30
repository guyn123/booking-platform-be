package com.example.booking.media.storage;

import com.example.booking.common.exception.AppException;
import com.example.booking.common.exception.ErrorCode;
import com.example.booking.media.config.StorageProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Lưu trữ file ảnh trên ổ đĩa local ({@code uploads/venues/{venueId}/{uuid}.{ext}}),
 * luôn kiểm tra chặt định dạng {@code storageKey} và ranh giới thư mục gốc để chống path traversal.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LocalDiskImageStorageService implements ImageStorageService {

    private static final Pattern SAFE_STORAGE_KEY =
            Pattern.compile("^venues/[0-9a-fA-F\\-]+/[0-9a-fA-F\\-]+\\.(jpg|png|webp)$");

    private final StorageProperties properties;

    @Override
    public void store(String storageKey, byte[] content, String contentType) {
        Path target = resolveSafePath(storageKey);
        try {
            Path parent = target.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.write(
                    target,
                    content,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING,
                    StandardOpenOption.WRITE
            );
        } catch (IOException ex) {
            log.error("Failed to write image file for storageKey={}: {}", storageKey, ex.getMessage());
            throw new AppException(ErrorCode.IMAGE_STORAGE_ERROR, "Không thể lưu file hình ảnh xuống ổ đĩa");
        }
    }

    @Override
    public Optional<byte[]> load(String storageKey) {
        Path target = resolveSafePath(storageKey);
        if (!Files.exists(target) || !Files.isRegularFile(target)) {
            return Optional.empty();
        }
        try {
            return Optional.of(Files.readAllBytes(target));
        } catch (IOException ex) {
            log.error("Failed to read image file for storageKey={}: {}", storageKey, ex.getMessage());
            throw new AppException(ErrorCode.IMAGE_STORAGE_ERROR, "Không thể đọc file hình ảnh");
        }
    }

    @Override
    public void delete(String storageKey) {
        if (storageKey == null || storageKey.isBlank()) {
            return;
        }
        try {
            Path target = resolveSafePath(storageKey);
            if (Files.exists(target) && Files.isRegularFile(target)) {
                Files.deleteIfExists(target);
            }
        } catch (AppException ex) {
            log.warn("Refused deleting unsafe storageKey={}: {}", storageKey, ex.getMessage());
        } catch (IOException ex) {
            log.warn("Failed to delete image file for storageKey={}: {}", storageKey, ex.getMessage());
        }
    }

    @Override
    public String resolvePublicUrl(UUID imageId, String storageKey) {
        return "/api/v1/public/images/" + imageId;
    }

    private Path resolveSafePath(String storageKey) {
        if (storageKey == null || !SAFE_STORAGE_KEY.matcher(storageKey).matches()) {
            throw new AppException(ErrorCode.INVALID_IMAGE_FILE, "Đường dẫn lưu trữ ảnh không hợp lệ");
        }
        Path rootDir = Path.of(properties.resolvedLocalDir()).toAbsolutePath().normalize();
        Path resolved = rootDir.resolve(storageKey).normalize();

        if (!resolved.startsWith(rootDir) || resolved.getNameCount() < rootDir.getNameCount() + 2) {
            throw new AppException(ErrorCode.INVALID_IMAGE_FILE, "Đường dẫn lưu trữ vượt ra ngoài thư mục cho phép");
        }
        if (Files.isSymbolicLink(resolved)) {
            throw new AppException(ErrorCode.INVALID_IMAGE_FILE, "Không cho phép truy cập liên kết tượng trưng");
        }
        return resolved;
    }
}
