package com.example.booking.media.service;

import com.example.booking.common.exception.AppException;
import com.example.booking.common.exception.ErrorCode;
import com.example.booking.media.config.StorageProperties;
import com.example.booking.media.dto.ReorderVenueImagesRequest;
import com.example.booking.media.dto.UpdateVenueImageRequest;
import com.example.booking.media.dto.VenueImageResponse;
import com.example.booking.media.entity.VenueImage;
import com.example.booking.media.repository.VenueImageRepository;
import com.example.booking.media.storage.ImageStorageService;
import com.example.booking.media.util.ImageFileValidator;
import com.example.booking.resource.entity.Resource;
import com.example.booking.resource.repository.ResourceRepository;
import com.example.booking.venue.repository.VenueRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Nghiệp vụ tải lên, cập nhật, sắp xếp và xóa hình ảnh cơ sở / sân phòng ({@code venue_image}),
 * cô lập tuyệt đối theo {@code tenant_id} và tách rời tầng lưu trữ qua {@link ImageStorageService}.
 */
@Service
@RequiredArgsConstructor
public class VenueImageService {

    private final VenueImageRepository venueImageRepository;
    private final VenueRepository venueRepository;
    private final ResourceRepository resourceRepository;
    private final ImageStorageService imageStorageService;
    private final StorageProperties storageProperties;
    private final Clock clock;

    public record LoadedImage(byte[] bytes, String contentType) {
    }

    @Transactional(readOnly = true)
    public List<VenueImageResponse> listOwnerImages(UUID tenantId, UUID venueId) {
        UUID validTenantId = requireTenantId(tenantId);
        requireVenueInTenant(venueId, validTenantId);

        List<VenueImage> images = venueImageRepository
                .findAllByVenueIdAndTenantIdOrderBySortOrderAscCreatedAtAsc(venueId, validTenantId);
        return toResponses(images);
    }

    @Transactional(readOnly = true)
    public List<VenueImageResponse> listPublicImagesForVenue(UUID venueId) {
        List<VenueImage> images = venueImageRepository
                .findAllByVenueIdOrderBySortOrderAscCreatedAtAsc(venueId);
        return toResponses(images);
    }

    @Transactional(readOnly = true)
    public Map<UUID, List<VenueImageResponse>> listPublicImagesByVenueIds(Collection<UUID> venueIds) {
        if (venueIds == null || venueIds.isEmpty()) {
            return Map.of();
        }
        List<VenueImage> all = venueImageRepository.findAllByVenueIdInOrderBySortOrderAscCreatedAtAsc(venueIds);
        List<VenueImageResponse> responses = toResponses(all);
        Map<UUID, List<VenueImageResponse>> grouped = new LinkedHashMap<>();
        for (VenueImageResponse resp : responses) {
            grouped.computeIfAbsent(resp.venueId(), k -> new ArrayList<>()).add(resp);
        }
        return grouped;
    }

    @Transactional
    public VenueImageResponse uploadImage(
            UUID tenantId,
            UUID venueId,
            MultipartFile file,
            UUID resourceId,
            String altText
    ) {
        UUID validTenantId = requireTenantId(tenantId);
        requireVenueInTenant(venueId, validTenantId);

        if (file == null || file.isEmpty()) {
            throw new AppException(ErrorCode.INVALID_IMAGE_FILE, "Vui lòng chọn tệp hình ảnh để tải lên");
        }

        long currentCount = venueImageRepository.countByVenueIdAndTenantId(venueId, validTenantId);
        int maxAllowed = storageProperties.resolvedMaxImagesPerVenue();
        if (currentCount >= maxAllowed) {
            throw new AppException(
                    ErrorCode.IMAGE_LIMIT_EXCEEDED,
                    String.format("Mỗi cơ sở chỉ được lưu tối đa %d hình ảnh", maxAllowed)
            );
        }

        Resource linkedResource = null;
        if (resourceId != null) {
            linkedResource = resourceRepository.findByIdAndVenueIdAndTenantId(resourceId, venueId, validTenantId)
                    .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND));
        }

        byte[] rawBytes;
        try {
            rawBytes = file.getBytes();
        } catch (IOException ex) {
            throw new AppException(ErrorCode.INVALID_IMAGE_FILE, "Không thể đọc dữ liệu file ảnh tải lên");
        }

        ImageFileValidator.VerifiedImage verified = ImageFileValidator.validate(
                rawBytes,
                storageProperties.resolvedMaxImageSizeBytes()
        );

        String normalizedAlt = normalizeAltText(altText);
        String storageKey = String.format("venues/%s/%s.%s", venueId, UUID.randomUUID(), verified.extension());

        List<VenueImage> existing = venueImageRepository
                .findAllByVenueIdAndTenantIdOrderBySortOrderAscCreatedAtAsc(venueId, validTenantId);
        int nextSortOrder = existing.isEmpty()
                ? 0
                : existing.stream().mapToInt(VenueImage::getSortOrder).max().orElse(-1) + 1;

        imageStorageService.store(storageKey, rawBytes, verified.contentType());

        try {
            VenueImage saved = venueImageRepository.saveAndFlush(VenueImage.builder()
                    .tenantId(validTenantId)
                    .venueId(venueId)
                    .resourceId(linkedResource == null ? null : linkedResource.getId())
                    .storageKey(storageKey)
                    .contentType(verified.contentType())
                    .sizeBytes(verified.sizeBytes())
                    .altText(normalizedAlt)
                    .sortOrder(nextSortOrder)
                    .createdAt(Instant.now(clock))
                    .build());

            String publicUrl = imageStorageService.resolvePublicUrl(saved.getId(), saved.getStorageKey());
            return VenueImageResponse.from(
                    saved,
                    linkedResource == null ? null : linkedResource.getName(),
                    publicUrl
            );
        } catch (RuntimeException ex) {
            imageStorageService.delete(storageKey);
            throw ex;
        }
    }

    @Transactional
    public VenueImageResponse updateImage(
            UUID tenantId,
            UUID venueId,
            UUID imageId,
            UpdateVenueImageRequest request
    ) {
        UUID validTenantId = requireTenantId(tenantId);
        requireVenueInTenant(venueId, validTenantId);

        VenueImage existing = venueImageRepository.findByIdAndVenueIdAndTenantId(imageId, venueId, validTenantId)
                .orElseThrow(() -> new AppException(ErrorCode.IMAGE_NOT_FOUND));

        if (request.altText() != null) {
            existing.setAltText(normalizeAltText(request.altText()));
        }

        if (Boolean.TRUE.equals(request.clearResourceId())) {
            existing.setResourceId(null);
        } else if (request.resourceId() != null) {
            Resource linked = resourceRepository
                    .findByIdAndVenueIdAndTenantId(request.resourceId(), venueId, validTenantId)
                    .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND));
            existing.setResourceId(linked.getId());
        }

        if (request.sortOrder() != null) {
            existing.setSortOrder(request.sortOrder());
        }

        VenueImage saved = venueImageRepository.saveAndFlush(existing);
        String resourceName = saved.getResourceId() == null
                ? null
                : resourceRepository.findById(saved.getResourceId()).map(Resource::getName).orElse(null);

        return VenueImageResponse.from(
                saved,
                resourceName,
                imageStorageService.resolvePublicUrl(saved.getId(), saved.getStorageKey())
        );
    }

    @Transactional
    public List<VenueImageResponse> reorderImages(
            UUID tenantId,
            UUID venueId,
            ReorderVenueImagesRequest request
    ) {
        UUID validTenantId = requireTenantId(tenantId);
        requireVenueInTenant(venueId, validTenantId);

        List<VenueImage> allImages = venueImageRepository
                .findAllByVenueIdAndTenantIdOrderBySortOrderAscCreatedAtAsc(venueId, validTenantId);
        if (allImages.isEmpty()) {
            return List.of();
        }

        Map<UUID, VenueImage> byId = allImages.stream()
                .collect(Collectors.toMap(VenueImage::getId, Function.identity(), (a, b) -> a, LinkedHashMap::new));

        List<VenueImage> ordered = new ArrayList<>(allImages.size());
        Set<UUID> seen = new HashSet<>();

        for (UUID id : request.imageIds()) {
            if (id == null || !seen.add(id)) {
                continue;
            }
            VenueImage img = byId.get(id);
            if (img == null) {
                throw new AppException(ErrorCode.IMAGE_NOT_FOUND);
            }
            ordered.add(img);
        }
        // Keep any remaining venue images after the explicitly ordered ones
        for (VenueImage img : allImages) {
            if (seen.add(img.getId())) {
                ordered.add(img);
            }
        }

        for (int i = 0; i < ordered.size(); i++) {
            ordered.get(i).setSortOrder(i);
        }
        venueImageRepository.saveAllAndFlush(ordered);

        return toResponses(ordered);
    }

    @Transactional
    public void deleteImage(UUID tenantId, UUID venueId, UUID imageId) {
        UUID validTenantId = requireTenantId(tenantId);
        requireVenueInTenant(venueId, validTenantId);

        VenueImage existing = venueImageRepository.findByIdAndVenueIdAndTenantId(imageId, venueId, validTenantId)
                .orElseThrow(() -> new AppException(ErrorCode.IMAGE_NOT_FOUND));

        String storageKey = existing.getStorageKey();
        venueImageRepository.delete(existing);
        venueImageRepository.flush();

        deleteFromStorageAfterCommit(storageKey);
    }

    @Transactional(readOnly = true)
    public LoadedImage loadPublicImage(UUID imageId) {
        VenueImage image = venueImageRepository.findById(imageId)
                .orElseThrow(() -> new AppException(ErrorCode.IMAGE_NOT_FOUND));
        byte[] bytes = imageStorageService.load(image.getStorageKey())
                .orElseThrow(() -> new AppException(ErrorCode.IMAGE_NOT_FOUND));
        return new LoadedImage(bytes, image.getContentType());
    }

    private List<VenueImageResponse> toResponses(List<VenueImage> images) {
        if (images.isEmpty()) {
            return List.of();
        }
        Set<UUID> resourceIds = images.stream()
                .map(VenueImage::getResourceId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<UUID, String> resourceNameById = resourceIds.isEmpty()
                ? Map.of()
                : resourceRepository.findAllById(resourceIds).stream()
                        .collect(Collectors.toMap(Resource::getId, Resource::getName, (a, b) -> a));

        return images.stream()
                .map(img -> VenueImageResponse.from(
                        img,
                        img.getResourceId() == null ? null : resourceNameById.get(img.getResourceId()),
                        imageStorageService.resolvePublicUrl(img.getId(), img.getStorageKey())
                ))
                .toList();
    }

    private void deleteFromStorageAfterCommit(String storageKey) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    imageStorageService.delete(storageKey);
                }
            });
        } else {
            imageStorageService.delete(storageKey);
        }
    }

    private void requireVenueInTenant(UUID venueId, UUID tenantId) {
        venueRepository.findByIdAndTenantId(venueId, tenantId)
                .orElseThrow(() -> new AppException(ErrorCode.VENUE_NOT_FOUND));
    }

    private static UUID requireTenantId(UUID tenantId) {
        if (tenantId == null) {
            throw new AppException(ErrorCode.FORBIDDEN, "Tài khoản chưa thuộc tổ chức/tenant nào");
        }
        return tenantId;
    }

    private static String normalizeAltText(String raw) {
        if (raw == null) return null;
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return null;
        return trimmed.length() > 200 ? trimmed.substring(0, 200) : trimmed;
    }
}
