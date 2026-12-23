package com.example.booking.resource.service;

import com.example.booking.common.exception.AppException;
import com.example.booking.common.exception.ErrorCode;
import com.example.booking.resource.dto.CreateResourceRequest;
import com.example.booking.resource.dto.ResourceResponse;
import com.example.booking.resource.dto.TenantResourceUsageResponse;
import com.example.booking.resource.dto.UpdateResourceRequest;
import com.example.booking.resource.entity.Resource;
import com.example.booking.resource.entity.ResourceType;
import com.example.booking.resource.repository.ResourceRepository;
import com.example.booking.resource.repository.ResourceTypeRepository;
import com.example.booking.resource.repository.TenantResourceUsageRepository;
import com.example.booking.resource.repository.TenantResourceUsageRepository.TenantResourceUsage;
import com.example.booking.tenant.repository.TenantRepository;
import com.example.booking.venue.repository.VenueRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Nghiệp vụ CRUD tài nguyên (sân/phòng) cô lập theo tenant/venue và kiểm soát hạn mức gói dịch vụ từ {@code v_tenant_resource_usage}.
 */
@Service
@RequiredArgsConstructor
public class ResourceService {

    private static final int MAX_ATTRIBUTE_KEYS = 50;

    private final ResourceRepository resourceRepository;
    private final ResourceTypeRepository resourceTypeRepository;
    private final VenueRepository venueRepository;
    private final TenantRepository tenantRepository;
    private final TenantResourceUsageRepository usageRepository;

    @Transactional(readOnly = true)
    public TenantResourceUsageResponse getTenantResourceUsage(UUID tenantId) {
        UUID validTenantId = requireTenantId(tenantId);
        TenantResourceUsage usage = usageRepository.findByTenantId(validTenantId)
                .orElseThrow(() -> new AppException(ErrorCode.TENANT_NOT_FOUND));
        return TenantResourceUsageResponse.from(usage);
    }

    @Transactional(readOnly = true)
    public List<ResourceResponse> listResources(
            UUID tenantId,
            UUID venueId,
            UUID resourceTypeId,
            boolean activeOnly
    ) {
        UUID validTenantId = requireTenantId(tenantId);
        requireVenueInTenant(venueId, validTenantId);

        List<Resource> resources = resourceRepository.findAllInVenue(
                venueId, validTenantId, resourceTypeId, activeOnly
        );
        if (resources.isEmpty()) {
            return List.of();
        }

        Set<UUID> typeIds = resources.stream()
                .map(Resource::getResourceTypeId)
                .collect(Collectors.toSet());
        Map<UUID, ResourceType> typesById = resourceTypeRepository.findAllByIdIn(typeIds)
                .stream()
                .collect(Collectors.toMap(ResourceType::getId, Function.identity()));

        return resources.stream()
                .map(r -> ResourceResponse.from(r, typesById.get(r.getResourceTypeId())))
                .toList();
    }

    @Transactional(readOnly = true)
    public ResourceResponse getResource(UUID tenantId, UUID venueId, UUID resourceId) {
        UUID validTenantId = requireTenantId(tenantId);
        requireVenueInTenant(venueId, validTenantId);

        Resource resource = requireResourceInVenue(resourceId, venueId, validTenantId);
        ResourceType type = resourceTypeRepository.findById(resource.getResourceTypeId()).orElse(null);
        return ResourceResponse.from(resource, type);
    }

    @Transactional
    public ResourceResponse createResource(UUID tenantId, UUID venueId, CreateResourceRequest request) {
        UUID validTenantId = requireTenantId(tenantId);
        requireVenueInTenant(venueId, validTenantId);

        ResourceType resourceType = requireAccessibleResourceType(request.resourceTypeId(), validTenantId, true);
        String trimmedName = normalizeAndValidateName(request.name());
        validateCapacity(request.capacity());
        Map<String, Object> sanitizedAttributes = sanitizeAttributes(request.attributes());

        if (resourceRepository.existsByVenueIdAndNameIgnoreCase(venueId, trimmedName)) {
            throw new AppException(ErrorCode.RESOURCE_NAME_ALREADY_EXISTS);
        }

        boolean targetActive = request.active() == null || request.active();
        if (targetActive) {
            enforceResourceQuota(validTenantId);
        }

        Resource entity = Resource.builder()
                .tenantId(validTenantId)
                .venueId(venueId)
                .resourceTypeId(resourceType.getId())
                .name(trimmedName)
                .description(trimToNull(request.description()))
                .capacity(request.capacity())
                .attributes(sanitizedAttributes)
                .active(targetActive)
                .sortOrder(request.sortOrder() == null ? 0 : request.sortOrder())
                .build();

        Resource saved = resourceRepository.save(entity);
        return ResourceResponse.from(saved, resourceType);
    }

    @Transactional
    public ResourceResponse updateResource(
            UUID tenantId,
            UUID venueId,
            UUID resourceId,
            UpdateResourceRequest request
    ) {
        UUID validTenantId = requireTenantId(tenantId);
        requireVenueInTenant(venueId, validTenantId);

        Resource existing = requireResourceInVenue(resourceId, venueId, validTenantId);
        if (request.version() != null && !Objects.equals(request.version(), existing.getVersion())) {
            throw new AppException(ErrorCode.CONCURRENT_MODIFICATION);
        }

        boolean typeChanged = !Objects.equals(existing.getResourceTypeId(), request.resourceTypeId());
        ResourceType resourceType = requireAccessibleResourceType(
                request.resourceTypeId(), validTenantId, typeChanged
        );

        String trimmedName = normalizeAndValidateName(request.name());
        validateCapacity(request.capacity());
        Map<String, Object> sanitizedAttributes = sanitizeAttributes(request.attributes());

        if (resourceRepository.existsByVenueIdAndNameIgnoreCaseAndIdNot(venueId, trimmedName, existing.getId())) {
            throw new AppException(ErrorCode.RESOURCE_NAME_ALREADY_EXISTS);
        }

        boolean targetActive = request.active() == null ? existing.isActive() : request.active();
        if (!existing.isActive() && targetActive) {
            enforceResourceQuota(validTenantId);
        }

        existing.setResourceTypeId(resourceType.getId());
        existing.setName(trimmedName);
        existing.setDescription(trimToNull(request.description()));
        existing.setCapacity(request.capacity());
        existing.setAttributes(sanitizedAttributes);
        existing.setActive(targetActive);
        if (request.sortOrder() != null) {
            existing.setSortOrder(request.sortOrder());
        }

        Resource saved = resourceRepository.saveAndFlush(existing);
        return ResourceResponse.from(saved, resourceType);
    }

    @Transactional
    public void deleteResource(UUID tenantId, UUID venueId, UUID resourceId) {
        UUID validTenantId = requireTenantId(tenantId);
        requireVenueInTenant(venueId, validTenantId);

        Resource existing = requireResourceInVenue(resourceId, venueId, validTenantId);
        try {
            resourceRepository.delete(existing);
            resourceRepository.flush();
        } catch (DataIntegrityViolationException ex) {
            throw new AppException(ErrorCode.RESOURCE_IN_USE);
        }
    }

    private void enforceResourceQuota(UUID tenantId) {
        tenantRepository.findByIdForUpdate(tenantId)
                .orElseThrow(() -> new AppException(ErrorCode.TENANT_NOT_FOUND));

        TenantResourceUsage usage = usageRepository.findByTenantId(tenantId)
                .orElseThrow(() -> new AppException(ErrorCode.TENANT_NOT_FOUND));

        if (usage.isLimitReached()) {
            throw new AppException(
                    ErrorCode.RESOURCE_LIMIT_EXCEEDED,
                    String.format(
                            "Gói %s chỉ cho phép tối đa %d tài nguyên đang hoạt động (hiện có %d)",
                            usage.planCode(),
                            usage.maxResources(),
                            usage.activeResources()
                    )
            );
        }
    }

    private UUID requireTenantId(UUID tenantId) {
        if (tenantId == null) {
            throw new AppException(ErrorCode.FORBIDDEN, "Tài khoản chưa thuộc tổ chức/tenant nào");
        }
        return tenantId;
    }

    private void requireVenueInTenant(UUID venueId, UUID tenantId) {
        venueRepository.findByIdAndTenantId(venueId, tenantId)
                .orElseThrow(() -> new AppException(ErrorCode.VENUE_NOT_FOUND));
    }

    private Resource requireResourceInVenue(UUID resourceId, UUID venueId, UUID tenantId) {
        return resourceRepository.findByIdAndVenueIdAndTenantId(resourceId, venueId, tenantId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND));
    }

    private ResourceType requireAccessibleResourceType(UUID resourceTypeId, UUID tenantId, boolean mustBeActive) {
        ResourceType type = resourceTypeRepository.findAccessibleById(resourceTypeId, tenantId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_TYPE_NOT_FOUND));
        if (mustBeActive && !type.isActive()) {
            throw new AppException(ErrorCode.VALIDATION_ERROR, "Loại tài nguyên hiện đang tạm ngưng hoạt động");
        }
        return type;
    }

    private String normalizeAndValidateName(String rawName) {
        String trimmed = rawName == null ? "" : rawName.trim();
        if (trimmed.isEmpty() || trimmed.length() > 120) {
            throw new AppException(ErrorCode.VALIDATION_ERROR, "Tên tài nguyên phải dài từ 1 đến 120 ký tự");
        }
        return trimmed;
    }

    private void validateCapacity(Integer capacity) {
        if (capacity != null && capacity <= 0) {
            throw new AppException(ErrorCode.VALIDATION_ERROR, "Sức chứa phải lớn hơn 0");
        }
    }

    private Map<String, Object> sanitizeAttributes(Map<String, Object> rawAttributes) {
        if (rawAttributes == null || rawAttributes.isEmpty()) {
            return new LinkedHashMap<>();
        }
        if (rawAttributes.size() > MAX_ATTRIBUTE_KEYS) {
            throw new AppException(
                    ErrorCode.VALIDATION_ERROR,
                    "Thuộc tính tài nguyên chỉ hỗ trợ tối đa " + MAX_ATTRIBUTE_KEYS + " khóa"
            );
        }
        Map<String, Object> cleaned = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : rawAttributes.entrySet()) {
            String key = entry.getKey() == null ? "" : entry.getKey().trim();
            if (key.isEmpty() || key.length() > 80) {
                throw new AppException(ErrorCode.VALIDATION_ERROR, "Tên khóa thuộc tính không hợp lệ");
            }
            cleaned.put(key, entry.getValue());
        }
        return cleaned;
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
