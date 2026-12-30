package com.example.booking.media.util;

import com.example.booking.common.exception.AppException;
import com.example.booking.common.exception.ErrorCode;

/**
 * Kiểm chứng tệp ảnh bằng chữ ký byte đầu tệp (magic bytes) thay vì tin phần mở rộng hay header Content-Type.
 * Chỉ chấp nhận JPEG, PNG và WebP (chặn tuyệt đối SVG/HTML/script để phòng Stored XSS).
 */
public final class ImageFileValidator {

    private ImageFileValidator() {
    }

    public record VerifiedImage(
            String contentType,
            String extension,
            int sizeBytes
    ) {
    }

    public static VerifiedImage validate(byte[] bytes, long maxSizeBytes) {
        if (bytes == null || bytes.length == 0) {
            throw new AppException(ErrorCode.INVALID_IMAGE_FILE, "File ảnh không được để trống");
        }
        if (bytes.length > maxSizeBytes) {
            long maxMb = Math.max(1L, maxSizeBytes / (1024L * 1024L));
            throw new AppException(
                    ErrorCode.INVALID_IMAGE_FILE,
                    String.format("Dung lượng ảnh vượt quá giới hạn tối đa %dMB", maxMb)
            );
        }

        if (isJpeg(bytes)) {
            return new VerifiedImage("image/jpeg", "jpg", bytes.length);
        }
        if (isPng(bytes)) {
            return new VerifiedImage("image/png", "png", bytes.length);
        }
        if (isWebp(bytes)) {
            return new VerifiedImage("image/webp", "webp", bytes.length);
        }

        throw new AppException(
                ErrorCode.INVALID_IMAGE_FILE,
                "Định dạng ảnh không được hỗ trợ; vui lòng chọn file JPG, PNG hoặc WebP hợp lệ"
        );
    }

    private static boolean isJpeg(byte[] b) {
        return b.length >= 3
                && (b[0] & 0xFF) == 0xFF
                && (b[1] & 0xFF) == 0xD8
                && (b[2] & 0xFF) == 0xFF;
    }

    private static boolean isPng(byte[] b) {
        return b.length >= 8
                && (b[0] & 0xFF) == 0x89
                && b[1] == 0x50
                && b[2] == 0x4E
                && b[3] == 0x47
                && b[4] == 0x0D
                && b[5] == 0x0A
                && b[6] == 0x1A
                && b[7] == 0x0A;
    }

    private static boolean isWebp(byte[] b) {
        return b.length >= 12
                && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P';
    }
}
