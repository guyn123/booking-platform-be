package com.example.booking.media.storage;

import com.example.booking.common.exception.AppException;
import com.example.booking.common.exception.ErrorCode;
import com.example.booking.media.config.StorageProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LocalDiskImageStorageServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void storeLoadAndDelete_validStorageKey_persistsAndRemovesFile() {
        StorageProperties props = new StorageProperties("local", tempDir.toString(), 5_242_880L, 30);
        LocalDiskImageStorageService storage = new LocalDiskImageStorageService(props);

        String key = "venues/" + UUID.randomUUID() + "/" + UUID.randomUUID() + ".png";
        byte[] content = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};

        storage.store(key, content, "image/png");

        assertThat(storage.load(key)).isPresent();
        assertThat(storage.load(key).get()).isEqualTo(content);

        storage.delete(key);
        assertThat(storage.load(key)).isEmpty();
    }

    @Test
    void storeAndLoad_pathTraversalOrUnsafeExtension_throwsInvalidImageFile() {
        StorageProperties props = new StorageProperties("local", tempDir.toString(), 5_242_880L, 30);
        LocalDiskImageStorageService storage = new LocalDiskImageStorageService(props);

        assertThatThrownBy(() -> storage.store("../escape.jpg", new byte[]{1, 2, 3}, "image/jpeg"))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_IMAGE_FILE);

        assertThatThrownBy(() -> storage.load("venues/../../etc/passwd"))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_IMAGE_FILE);

        assertThatThrownBy(() -> storage.store("venues/" + UUID.randomUUID() + "/evil.svg", new byte[]{1}, "image/svg+xml"))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_IMAGE_FILE);
    }
}
