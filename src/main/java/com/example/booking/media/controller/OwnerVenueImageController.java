package com.example.booking.media.controller;

import com.example.booking.common.api.ApiResponse;
import com.example.booking.media.dto.ReorderVenueImagesRequest;
import com.example.booking.media.dto.UpdateVenueImageRequest;
import com.example.booking.media.dto.VenueImageResponse;
import com.example.booking.media.service.VenueImageService;
import com.example.booking.security.SecurityUtils;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.UUID;

/**
 * REST API dành riêng cho Chủ cơ sở ({@code OWNER}) tải lên, cập nhật, sắp xếp và xóa hình ảnh cơ sở / sân phòng.
 */
@RestController
@RequestMapping("/api/v1/owner/venues/{venueId}/images")
@PreAuthorize("hasRole('OWNER')")
@RequiredArgsConstructor
public class OwnerVenueImageController {

    private final VenueImageService venueImageService;

    @GetMapping
    public ApiResponse<List<VenueImageResponse>> listImages(@PathVariable UUID venueId) {
        return ApiResponse.ok(
                venueImageService.listOwnerImages(SecurityUtils.getCurrentTenantId(), venueId)
        );
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<VenueImageResponse> uploadImage(
            @PathVariable UUID venueId,
            @RequestPart("file") MultipartFile file,
            @RequestParam(required = false) UUID resourceId,
            @RequestParam(required = false) String altText
    ) {
        VenueImageResponse uploaded = venueImageService.uploadImage(
                SecurityUtils.getCurrentTenantId(),
                venueId,
                file,
                resourceId,
                altText
        );
        return ApiResponse.ok("Tải lên hình ảnh thành công", uploaded);
    }

    @PatchMapping("/{imageId}")
    public ApiResponse<VenueImageResponse> updateImage(
            @PathVariable UUID venueId,
            @PathVariable UUID imageId,
            @Valid @RequestBody UpdateVenueImageRequest request
    ) {
        VenueImageResponse updated = venueImageService.updateImage(
                SecurityUtils.getCurrentTenantId(),
                venueId,
                imageId,
                request
        );
        return ApiResponse.ok("Cập nhật thông tin hình ảnh thành công", updated);
    }

    @PutMapping("/reorder")
    public ApiResponse<List<VenueImageResponse>> reorderImages(
            @PathVariable UUID venueId,
            @Valid @RequestBody ReorderVenueImagesRequest request
    ) {
        List<VenueImageResponse> reordered = venueImageService.reorderImages(
                SecurityUtils.getCurrentTenantId(),
                venueId,
                request
        );
        return ApiResponse.ok("Đã cập nhật thứ tự hiển thị hình ảnh", reordered);
    }

    @DeleteMapping("/{imageId}")
    public ApiResponse<Void> deleteImage(
            @PathVariable UUID venueId,
            @PathVariable UUID imageId
    ) {
        venueImageService.deleteImage(SecurityUtils.getCurrentTenantId(), venueId, imageId);
        return ApiResponse.ok("Đã xóa hình ảnh thành công", null);
    }
}
