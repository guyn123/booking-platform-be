package com.example.booking.resource.service;

import com.example.booking.common.exception.AppException;
import com.example.booking.common.exception.ErrorCode;
import com.example.booking.resource.dto.CreateResourceTypeRequest;
import com.example.booking.resource.dto.ResourceTypeResponse;
import com.example.booking.resource.dto.UpdateResourceTypeRequest;
import com.example.booking.resource.entity.ResourceType;
import com.example.booking.resource.entity.enums.ResourceCategory;
import com.example.booking.resource.repository.ResourceRepository;
import com.example.booking.resource.repository.ResourceTypeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.regex.Pattern;

/**
 * Nghiệp vụ quản lý loại tài nguyên (hệ thống mặc định & tùy chỉnh theo tenant).
 */
@Service
@RequiredArgsConstructor
public class ResourceTypeService {

    private static final Pattern CODE_PATTERN = Pattern.compile("^[A-Z0-9_]+$");
    private static final Set<Short> ALLOWED_SLOT_MINUTES = Set.of(
            (short) 15, (short) 30, (short) 45, (short) 60, (short) 90, (short) 120
    );
    private static final int MAX_SCHEMA_FIELDS = 30;

    private final ResourceTypeRepository resourceTypeRepository;
    private final ResourceRepository resourceRepository;

    @Transactional(readOnly = true)
    public List<ResourceTypeResponse> listAvailableForTenant(
            UUID tenantId,
            ResourceCategory category,
            boolean includeInactive
    ) {
        UUID validTenantId = requireTenantId(tenantId);
        return resourceTypeRepository.findAllAvailableForTenant(validTenantId, category, includeInactive)
                .stream()
                .map(ResourceTypeResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public ResourceTypeResponse getAccessibleById(UUID tenantId, UUID resourceTypeId) {
        UUID validTenantId = requireTenantId(tenantId);
        ResourceType type = resourceTypeRepository.findAccessibleById(resourceTypeId, validTenantId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_TYPE_NOT_FOUND));
        return ResourceTypeResponse.from(type);
    }

    @Transactional
    public ResourceTypeResponse createCustomType(UUID tenantId, CreateResourceTypeRequest request) {
        UUID validTenantId = requireTenantId(tenantId);
        String normalizedCode = normalizeAndValidateCode(request.code());
        short slotMinutes = resolveAndValidateSlotMinutes(request.slotMinutes());
        List<Map<String, Object>> attributeSchema = sanitizeSchemaList(request.attributeSchema(), "attributeSchema");
        List<Map<String, Object>> filterSchema = sanitizeSchemaList(request.filterSchema(), "filterSchema");

        if (resourceTypeRepository.existsByTenantIdAndCodeIgnoreCase(validTenantId, normalizedCode)) {
            throw new AppException(ErrorCode.RESOURCE_TYPE_CODE_ALREADY_EXISTS);
        }

        ResourceType entity = ResourceType.builder()
                .tenantId(validTenantId)
                .code(normalizedCode)
                .name(request.name().trim())
                .category(request.category())
                .icon(trimToNull(request.icon()))
                .slotMinutes(slotMinutes)
                .attributeSchema(attributeSchema)
                .filterSchema(filterSchema)
                .policyKey(resolvePolicyKey(request.policyKey()))
                .sortOrder(request.sortOrder() == null ? 0 : request.sortOrder())
                .active(true)
                .build();

        ResourceType saved = resourceTypeRepository.save(entity);
        return ResourceTypeResponse.from(saved);
    }

    @Transactional
    public ResourceTypeResponse updateCustomType(
            UUID tenantId,
            UUID resourceTypeId,
            UpdateResourceTypeRequest request
    ) {
        UUID validTenantId = requireTenantId(tenantId);
        ResourceType existing = resourceTypeRepository.findAccessibleById(resourceTypeId, validTenantId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_TYPE_NOT_FOUND));

        if (existing.getTenantId() == null) {
            throw new AppException(
                    ErrorCode.FORBIDDEN,
                    "Không thể chỉnh sửa loại tài nguyên chuẩn của hệ thống"
            );
        }

        String normalizedCode = normalizeAndValidateCode(request.code());
        short slotMinutes = resolveAndValidateSlotMinutes(request.slotMinutes());
        List<Map<String, Object>> attributeSchema = sanitizeSchemaList(request.attributeSchema(), "attributeSchema");
        List<Map<String, Object>> filterSchema = sanitizeSchemaList(request.filterSchema(), "filterSchema");

        if (resourceTypeRepository.existsByTenantIdAndCodeIgnoreCaseAndIdNot(
                validTenantId, normalizedCode, existing.getId()
        )) {
            throw new AppException(ErrorCode.RESOURCE_TYPE_CODE_ALREADY_EXISTS);
        }

        existing.setCode(normalizedCode);
        existing.setName(request.name().trim());
        existing.setCategory(request.category());
        existing.setIcon(trimToNull(request.icon()));
        existing.setSlotMinutes(slotMinutes);
        existing.setAttributeSchema(attributeSchema);
        existing.setFilterSchema(filterSchema);
        existing.setPolicyKey(resolvePolicyKey(request.policyKey()));
        if (request.sortOrder() != null) {
            existing.setSortOrder(request.sortOrder());
        }
        if (request.active() != null) {
            existing.setActive(request.active());
        }

        ResourceType saved = resourceTypeRepository.saveAndFlush(existing);
        return ResourceTypeResponse.from(saved);
    }

    @Transactional
    public void deleteCustomType(UUID tenantId, UUID resourceTypeId) {
        UUID validTenantId = requireTenantId(tenantId);
        ResourceType existing = resourceTypeRepository.findAccessibleById(resourceTypeId, validTenantId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_TYPE_NOT_FOUND));

        if (existing.getTenantId() == null) {
            throw new AppException(
                    ErrorCode.FORBIDDEN,
                    "Không thể xóa loại tài nguyên chuẩn của hệ thống"
            );
        }

        if (resourceRepository.existsByResourceTypeId(existing.getId())) {
            throw new AppException(ErrorCode.RESOURCE_TYPE_IN_USE);
        }

        resourceTypeRepository.delete(existing);
    }

    private UUID requireTenantId(UUID tenantId) {
        if (tenantId == null) {
            throw new AppException(ErrorCode.FORBIDDEN, "Tài khoản chưa thuộc tổ chức/tenant nào");
        }
        return tenantId;
    }

    private String normalizeAndValidateCode(String rawCode) {
        String normalized = rawCode == null ? "" : rawCode.trim().toUpperCase(Locale.ROOT);
        if (normalized.length() < 2 || normalized.length() > 50 || !CODE_PATTERN.matcher(normalized).matches()) {
            throw new AppException(
                    ErrorCode.VALIDATION_ERROR,
                    "Mã loại tài nguyên phải dài 2–50 ký tự, chỉ gồm chữ hoa, số và dấu gạch dưới"
            );
        }
        return normalized;
    }

    private short resolveAndValidateSlotMinutes(Short rawSlotMinutes) {
        short slotMinutes = rawSlotMinutes == null ? ResourceType.DEFAULT_SLOT_MINUTES : rawSlotMinutes;
        if (!ALLOWED_SLOT_MINUTES.contains(slotMinutes)) {
            throw new AppException(ErrorCode.INVALID_SLOT_MINUTES);
        }
        return slotMinutes;
    }

    private List<Map<String, Object>> sanitizeSchemaList(List<Map<String, Object>> schema, String fieldName) {
        if (schema == null) {
            return new ArrayList<>();
        }
        if (schema.size() > MAX_SCHEMA_FIELDS) {
            throw new AppException(
                    ErrorCode.VALIDATION_ERROR,
                    fieldName + " chỉ hỗ trợ tối đa " + MAX_SCHEMA_FIELDS + " trường"
            );
        }
        List<Map<String, Object>> cleaned = new ArrayList<>(schema.size());
        for (Map<String, Object> item : schema) {
            if (item == null || item.isEmpty()) {
                throw new AppException(ErrorCode.VALIDATION_ERROR, fieldName + " chứa phần tử không hợp lệ");
            }
            cleaned.add(new LinkedHashMap<>(item));
        }
        return cleaned;
    }

    private String resolvePolicyKey(String policyKey) {
        String trimmed = trimToNull(policyKey);
        return trimmed == null ? ResourceType.DEFAULT_POLICY_KEY : trimmed.toUpperCase(Locale.ROOT);
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
