package com.example.booking.pricing.service;

import com.example.booking.common.exception.AppException;
import com.example.booking.common.exception.ErrorCode;
import com.example.booking.policy.entity.BookingPolicy;
import com.example.booking.policy.repository.BookingPolicyRepository;
import com.example.booking.pricing.dto.*;
import com.example.booking.pricing.entity.PricingRule;
import com.example.booking.pricing.repository.PricingRuleRepository;
import com.example.booking.resource.entity.Resource;
import com.example.booking.resource.entity.ResourceType;
import com.example.booking.resource.repository.ResourceRepository;
import com.example.booking.resource.repository.ResourceTypeRepository;
import com.example.booking.venue.repository.VenueRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Nghiệp vụ CRUD quy tắc giá ({@link PricingRule}) và tính thử giá theo cơ sở.
 */
@Service
@RequiredArgsConstructor
public class PricingRuleService {

    private final PricingRuleRepository pricingRuleRepository;
    private final VenueRepository venueRepository;
    private final ResourceTypeRepository resourceTypeRepository;
    private final ResourceRepository resourceRepository;
    private final BookingPolicyRepository bookingPolicyRepository;
    private final PricingCalculatorService pricingCalculatorService;

    @Transactional(readOnly = true)
    public List<PricingRuleResponse> listRules(
            UUID tenantId,
            UUID venueId,
            UUID resourceTypeId,
            UUID resourceId,
            boolean activeOnly
    ) {
        UUID validTenantId = requireTenantId(tenantId);
        requireVenueInTenant(venueId, validTenantId);

        List<PricingRule> rules = pricingRuleRepository.findAllInVenue(
                venueId, validTenantId, resourceTypeId, resourceId, activeOnly
        );
        if (rules.isEmpty()) {
            return List.of();
        }

        Set<UUID> typeIds = rules.stream()
                .map(PricingRule::getResourceTypeId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<UUID, ResourceType> typesById = typeIds.isEmpty()
                ? Map.of()
                : resourceTypeRepository.findAllByIdIn(typeIds).stream()
                        .collect(Collectors.toMap(ResourceType::getId, Function.identity()));

        Set<UUID> resIds = rules.stream()
                .map(PricingRule::getResourceId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<UUID, Resource> resourcesById = resIds.isEmpty()
                ? Map.of()
                : resourceRepository.findAllById(resIds).stream()
                        .collect(Collectors.toMap(Resource::getId, Function.identity()));

        return rules.stream()
                .map(rule -> PricingRuleResponse.from(
                        rule,
                        rule.getResourceTypeId() == null ? null : typesById.get(rule.getResourceTypeId()),
                        rule.getResourceId() == null ? null : resourcesById.get(rule.getResourceId())
                ))
                .toList();
    }

    @Transactional
    public PricingRuleResponse createRule(UUID tenantId, UUID venueId, CreatePricingRuleRequest request) {
        UUID validTenantId = requireTenantId(tenantId);
        requireVenueInTenant(venueId, validTenantId);

        ResolvedScope scope = resolveAndValidateScope(
                validTenantId, venueId, request.resourceTypeId(), request.resourceId()
        );
        List<Short> normalizedDays = normalizeAndValidateDays(request.daysOfWeek());
        validateTimeAndDateWindow(request.startTime(), request.endTime(), request.validFrom(), request.validTo());
        validatePrice(request.pricePerHour());

        PricingRule entity = PricingRule.builder()
                .tenantId(validTenantId)
                .venueId(venueId)
                .resourceTypeId(scope.resourceType() == null ? null : scope.resourceType().getId())
                .resourceId(scope.resource() == null ? null : scope.resource().getId())
                .name(normalizeName(request.name()))
                .daysOfWeek(normalizedDays)
                .startTime(request.startTime())
                .endTime(request.endTime())
                .pricePerHour(request.pricePerHour())
                .priority(request.priority() == null ? 0 : request.priority())
                .validFrom(request.validFrom())
                .validTo(request.validTo())
                .active(request.active() == null || request.active())
                .build();

        PricingRule saved = pricingRuleRepository.save(entity);
        return PricingRuleResponse.from(saved, scope.resourceType(), scope.resource());
    }

    @Transactional
    public PricingRuleResponse updateRule(
            UUID tenantId,
            UUID venueId,
            UUID ruleId,
            UpdatePricingRuleRequest request
    ) {
        UUID validTenantId = requireTenantId(tenantId);
        requireVenueInTenant(venueId, validTenantId);

        PricingRule existing = pricingRuleRepository
                .findByIdAndVenueIdAndTenantId(ruleId, venueId, validTenantId)
                .orElseThrow(() -> new AppException(ErrorCode.PRICING_RULE_NOT_FOUND));

        ResolvedScope scope = resolveAndValidateScope(
                validTenantId, venueId, request.resourceTypeId(), request.resourceId()
        );
        List<Short> normalizedDays = normalizeAndValidateDays(request.daysOfWeek());
        validateTimeAndDateWindow(request.startTime(), request.endTime(), request.validFrom(), request.validTo());
        validatePrice(request.pricePerHour());

        existing.setResourceTypeId(scope.resourceType() == null ? null : scope.resourceType().getId());
        existing.setResourceId(scope.resource() == null ? null : scope.resource().getId());
        existing.setName(normalizeName(request.name()));
        existing.setDaysOfWeek(normalizedDays);
        existing.setStartTime(request.startTime());
        existing.setEndTime(request.endTime());
        existing.setPricePerHour(request.pricePerHour());
        if (request.priority() != null) {
            existing.setPriority(request.priority());
        }
        existing.setValidFrom(request.validFrom());
        existing.setValidTo(request.validTo());
        if (request.active() != null) {
            existing.setActive(request.active());
        }

        PricingRule saved = pricingRuleRepository.saveAndFlush(existing);
        return PricingRuleResponse.from(saved, scope.resourceType(), scope.resource());
    }

    @Transactional
    public void deleteRule(UUID tenantId, UUID venueId, UUID ruleId) {
        UUID validTenantId = requireTenantId(tenantId);
        requireVenueInTenant(venueId, validTenantId);

        PricingRule existing = pricingRuleRepository
                .findByIdAndVenueIdAndTenantId(ruleId, venueId, validTenantId)
                .orElseThrow(() -> new AppException(ErrorCode.PRICING_RULE_NOT_FOUND));
        pricingRuleRepository.delete(existing);
    }

    @Transactional(readOnly = true)
    public PriceCalculationResult previewPrice(UUID tenantId, UUID venueId, PricePreviewRequest request) {
        UUID validTenantId = requireTenantId(tenantId);
        requireVenueInTenant(venueId, validTenantId);

        Resource resource = resourceRepository
                .findByIdAndVenueIdAndTenantId(request.resourceId(), venueId, validTenantId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND));

        List<PricingRule> activeRules = pricingRuleRepository.findAllByVenueIdAndActiveTrue(venueId);
        BookingPolicy policy = bookingPolicyRepository
                .findByVenueIdAndResourceTypeIdAndTenantId(venueId, resource.getResourceTypeId(), validTenantId)
                .orElse(null);

        return pricingCalculatorService.calculate(
                resource,
                request.date(),
                request.startTime(),
                request.endTime(),
                activeRules,
                policy
        );
    }

    private ResolvedScope resolveAndValidateScope(
            UUID tenantId,
            UUID venueId,
            UUID resourceTypeId,
            UUID resourceId
    ) {
        if (resourceTypeId != null && resourceId != null) {
            throw new AppException(
                    ErrorCode.INVALID_PRICING_RULE,
                    "Chỉ chọn phạm vi theo Loại tài nguyên hoặc Tài nguyên cụ thể, không chọn cả hai"
            );
        }
        ResourceType resourceType = null;
        Resource resource = null;

        if (resourceTypeId != null) {
            resourceType = resourceTypeRepository.findAccessibleById(resourceTypeId, tenantId)
                    .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_TYPE_NOT_FOUND));
        } else if (resourceId != null) {
            resource = resourceRepository.findByIdAndVenueIdAndTenantId(resourceId, venueId, tenantId)
                    .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND));
        }
        return new ResolvedScope(resourceType, resource);
    }

    private List<Short> normalizeAndValidateDays(List<Short> rawDays) {
        if (rawDays == null || rawDays.isEmpty()) {
            return new ArrayList<>(PricingRule.ALL_DAYS);
        }
        TreeSet<Short> sortedUnique = new TreeSet<>();
        for (Short day : rawDays) {
            if (day == null || day < 1 || day > 7) {
                throw new AppException(
                        ErrorCode.INVALID_PRICING_RULE,
                        "Ngày trong tuần phải nằm trong khoảng 1 (Thứ 2) đến 7 (Chủ nhật)"
                );
            }
            sortedUnique.add(day);
        }
        return new ArrayList<>(sortedUnique);
    }

    private void validateTimeAndDateWindow(
            LocalTime startTime,
            LocalTime endTime,
            LocalDate validFrom,
            LocalDate validTo
    ) {
        if (startTime == null || endTime == null || !startTime.isBefore(endTime)) {
            throw new AppException(ErrorCode.INVALID_PRICING_RULE, "Giờ bắt đầu phải sớm hơn giờ kết thúc");
        }
        if (validFrom != null && validTo != null && validFrom.isAfter(validTo)) {
            throw new AppException(ErrorCode.INVALID_PRICING_RULE, "Ngày bắt đầu hiệu lực không được sau ngày kết thúc");
        }
    }

    private void validatePrice(Long pricePerHour) {
        if (pricePerHour == null || pricePerHour < 0) {
            throw new AppException(ErrorCode.INVALID_PRICING_RULE, "Đơn giá mỗi giờ không được âm");
        }
    }

    private String normalizeName(String rawName) {
        String trimmed = rawName == null ? "" : rawName.trim();
        if (trimmed.isEmpty() || trimmed.length() > 120) {
            throw new AppException(ErrorCode.INVALID_PRICING_RULE, "Tên quy tắc giá phải từ 1 đến 120 ký tự");
        }
        return trimmed;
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

    private record ResolvedScope(ResourceType resourceType, Resource resource) {
    }
}
