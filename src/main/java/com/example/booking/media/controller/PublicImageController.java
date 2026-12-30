package com.example.booking.media.controller;

import com.example.booking.media.service.VenueImageService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.UUID;

/**
 * Endpoint công khai trả nội dung tệp hình ảnh đã xác thực (kèm header {@code X-Content-Type-Options: nosniff}
 * và cache bất biến do mỗi ảnh có UUID riêng).
 */
@RestController
@RequestMapping("/api/v1/public/images")
@RequiredArgsConstructor
public class PublicImageController {

    private final VenueImageService venueImageService;

    @GetMapping("/{imageId}")
    public ResponseEntity<byte[]> getImage(@PathVariable UUID imageId) {
        VenueImageService.LoadedImage loaded = venueImageService.loadPublicImage(imageId);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(loaded.contentType()))
                .cacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable())
                .header("X-Content-Type-Options", "nosniff")
                .body(loaded.bytes());
    }
}
