package com.example.booking.media.util;

import com.example.booking.common.exception.AppException;
import com.example.booking.common.exception.ErrorCode;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ImageFileValidatorTest {

    private static final long MAX_5MB = 5L * 1024L * 1024L;

    @Test
    void validate_validJpegPngWebp_returnsVerifiedMetadata() {
        byte[] jpeg = new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0x00, 0x10};
        byte[] png = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00};
        byte[] webp = new byte[]{'R', 'I', 'F', 'F', 0x10, 0x00, 0x00, 0x00, 'W', 'E', 'B', 'P', 'V', 'P', '8'};

        ImageFileValidator.VerifiedImage vJpeg = ImageFileValidator.validate(jpeg, MAX_5MB);
        ImageFileValidator.VerifiedImage vPng = ImageFileValidator.validate(png, MAX_5MB);
        ImageFileValidator.VerifiedImage vWebp = ImageFileValidator.validate(webp, MAX_5MB);

        assertThat(vJpeg.contentType()).isEqualTo("image/jpeg");
        assertThat(vJpeg.extension()).isEqualTo("jpg");
        assertThat(vPng.contentType()).isEqualTo("image/png");
        assertThat(vPng.extension()).isEqualTo("png");
        assertThat(vWebp.contentType()).isEqualTo("image/webp");
        assertThat(vWebp.extension()).isEqualTo("webp");
    }

    @Test
    void validate_spoofedSvgOrHtmlPayload_rejectsWithInvalidImageFile() {
        byte[] svgPayload = "<svg xmlns=\"http://www.w3.org/2000/svg\" onload=\"alert(1)\"></svg>"
                .getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> ImageFileValidator.validate(svgPayload, MAX_5MB))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_IMAGE_FILE);
    }

    @Test
    void validate_emptyOrOversizedPayload_rejectsWithInvalidImageFile() {
        assertThatThrownBy(() -> ImageFileValidator.validate(new byte[0], MAX_5MB))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_IMAGE_FILE);

        byte[] oversized = new byte[1024];
        oversized[0] = (byte) 0xFF;
        oversized[1] = (byte) 0xD8;
        oversized[2] = (byte) 0xFF;

        assertThatThrownBy(() -> ImageFileValidator.validate(oversized, 512L))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_IMAGE_FILE);
    }
}
