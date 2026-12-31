package com.example.booking.admin.service;

import com.example.booking.admin.dto.AdminResourceTypeResponse;
import com.example.booking.admin.dto.UpsertSystemResourceTypeRequest;
import com.example.booking.audit.service.AuditLogService;
import com.example.booking.common.exception.AppException;
import com.example.booking.common.exception.ErrorCode;
import com.example.booking.policy.repository.BookingPolicyRepository;
import com.example.booking.pricing.repository.PricingRuleRepository;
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
 * Quản trị danh mục loại tài nguyên chuẩn cấp hệ thống ({@code resource_type} có {@code tenant_id IS NULL})
 * dành riêng cho {@code SUPER_ADMIN}.
 */
@Service
@RequiredArgsConstructor
public class AdminResourceTypeService {

    private static final Pattern CODE_PATTERN = Pattern.compile("^[A-Z0-9_]+$");
    private static final Set<Short> ALLOWED_SLOT_MINUTES = Set.of(
            (short) 15, (short) 30, (short) 45, (short) 60, (short) 90, (short) 120
    );
    private static final int MAX_SCHEMA_FIELDS = 30;

    private final ResourceTypeRepository resourceTypeRepository;
    private final ResourceRepository resourceRepository;
    private final BookingPolicyRepository bookingPolicyRepository;
    private final PricingRuleRepository pricingRuleRepository;
    private final AuditLogService auditLogService;

    @Transactional(readOnly = true)
    public List<AdminResourceTypeResponse> listSystemResourceTypes(
            ResourceCategory category,
            boolean includeInactive
    ) {
        List<ResourceType> types = category == null
                ? resourceTypeRepository.findAllByTenantIdIsNullOrderBySortOrderAscNameAsc()
                : resourceTypeRepository.findAllByTenantIdIsNullAndCategoryOrderBySortOrderAscNameAsc(category);

        List<ResourceType> filtered = includeInactive
                ? types
                : types.stream().filter(ResourceType::isActive).toList();

        if (filtered.isEmpty()) {
            return List.of();
        }

        List<UUID> typeIds = filtered.stream().map(ResourceType::getId).toList();
        Map<UUID, Long> usageByTypeId = new HashMap<>();
        for (Object[] row : resourceRepository.countGroupedByResourceTypeIds(typeIds)) {
            if (row[0] instanceof UUID id) {
                usageByTypeId.put(id, ((Number) row[1]).longValue());
            }
        }

        return filtered.stream()
                .map(rt -> AdminResourceTypeResponse.from(rt, usageByTypeId.getOrDefault(rt.getId(), 0L)))
                .toList();
    }

    @Transactional
    public AdminResourceTypeResponse createSystemResourceType(UpsertSystemResourceTypeRequest request) {
        String code = normalizeAndValidateCode(request.code());
        short slotMinutes = resolveAndValidateSlotMinutes(request.slotMinutes());
        List<Map<String, Object>> attributeSchema = sanitizeSchemaList(request.attributeSchema(), "attributeSchema");
        List<Map<String, Object>> filterSchema = sanitizeSchemaList(request.filterSchema(), "filterSchema");

        if (resourceTypeRepository.existsByTenantIdIsNullAndCodeIgnoreCase(code)) {
            throw new AppException(ErrorCode.RESOURCE_TYPE_CODE_ALREADY_EXISTS);
        }

        ResourceType saved = resourceTypeRepository.saveAndFlush(ResourceType.builder()
                .tenantId(null)
                .code(code)
                .name(request.name().trim())
                .category(request.category())
                .icon(trimToNull(request.icon()))
                .slotMinutes(slotMinutes)
                .attributeSchema(attributeSchema)
                .filterSchema(filterSchema)
                .policyKey(resolvePolicyKey(request.policyKey()))
                .sortOrder(request.sortOrder() == null ? 0 : request.sortOrder())
                .active(request.active() == null || request.active())
                .build());

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("code", saved.getCode());
        detail.put("name", saved.getName());
        detail.put("category", saved.getCategory().name());
        detail.put("slotMinutes", saved.getSlotMinutes());
        detail.put("active", saved.isActive());
        auditLogService.record(null, "SYSTEM_RESOURCE_TYPE_CREATED", "RESOURCE_TYPE", saved.getId().toString(), detail);

        return AdminResourceTypeResponse.from(saved, 0L);
    }

    @Transactional
    public AdminResourceTypeResponse updateSystemResourceType(UUID id, UpsertSystemResourceTypeRequest request) {
        ResourceType existing = resourceTypeRepository.findByIdAndTenantIdIsNull(id)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_TYPE_NOT_FOUND));

        String code = normalizeAndValidateCode(request.code());
        short slotMinutes = resolveAndValidateSlotMinutes(request.slotMinutes());
        List<Map<String, Object>> attributeSchema = sanitizeSchemaList(request.attributeSchema(), "attributeSchema");
        List<Map<String, Object>> filterSchema = sanitizeSchemaList(request.filterSchema(), "filterSchema");

        if (resourceTypeRepository.existsByTenantIdIsNullAndCodeIgnoreCaseAndIdNot(code, existing.getId())) {
            throw new AppException(ErrorCode.RESOURCE_TYPE_CODE_ALREADY_EXISTS);
        }

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("previousCode", existing.getCode());
        detail.put("code", code);
        detail.put("name", request.name().trim());
        detail.put("category", request.category().name());
        detail.put("slotMinutes", slotMinutes);
        detail.put("active", request.active() == null ? existing.isActive() : request.active());

        existing.setCode(code);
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
        auditLogService.record(null, "SYSTEM_RESOURCE_TYPE_UPDATED", "RESOURCE_TYPE", saved.getId().toString(), detail);

        long usageCount = resourceRepository.countGroupedByResourceTypeIds(List.of(saved.getId()))
                .stream()
                .findFirst()
                .map(row -> ((Number) row[1]).longValue())
                .orElse(0L);

        return AdminResourceTypeResponse.from(saved, usageCount);
    }

    @Transactional
    public void deleteSystemResourceType(UUID id) {
        ResourceType existing = resourceTypeRepository.findByIdAndTenantIdIsNull(id)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_TYPE_NOT_FOUND));

        if (resourceRepository.existsByResourceTypeId(existing.getId())
                || bookingPolicyRepository.existsByResourceTypeId(existing.getId())
                || pricingRuleRepository.existsByResourceTypeId(existing.getId())) {
            throw new AppException(ErrorCode.RESOURCE_TYPE_IN_USE);
        }

        resourceTypeRepository.delete(existing);

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("code", existing.getCode());
        detail.put("name", existing.getName());
        detail.put("category", existing.getCategory().name());
        auditLogService.record(null, "SYSTEM_RESOURCE_TYPE_DELETED", "RESOURCE_TYPE", existing.getId().toString(), detail);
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
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
