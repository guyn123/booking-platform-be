package com.example.booking.policy.service;

import com.example.booking.common.exception.AppException;
import com.example.booking.common.exception.ErrorCode;
import com.example.booking.policy.dto.BookingPolicyResponse;
import com.example.booking.policy.dto.UpsertBookingPolicyRequest;
import com.example.booking.policy.entity.BookingPolicy;
import com.example.booking.policy.repository.BookingPolicyRepository;
import com.example.booking.resource.entity.ResourceType;
import com.example.booking.resource.repository.ResourceTypeRepository;
import com.example.booking.venue.repository.VenueRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Nghiệp vụ cấu hình chính sách đặt chỗ (BookingPolicy) theo từng cơ sở và loại tài nguyên.
 */
@Service
@RequiredArgsConstructor
public class BookingPolicyService {

    private static final int MAX_EXTRA_KEYS = 30;

    private final BookingPolicyRepository policyRepository;
    private final VenueRepository venueRepository;
    private final ResourceTypeRepository resourceTypeRepository;

    @Transactional(readOnly = true)
    public List<BookingPolicyResponse> listPolicies(UUID tenantId, UUID venueId) {
        UUID validTenantId = requireTenantId(tenantId);
        requireVenueInTenant(venueId, validTenantId);

        List<BookingPolicy> policies = policyRepository
                .findAllByVenueIdAndTenantIdOrderByCreatedAtAsc(venueId, validTenantId);
        if (policies.isEmpty()) {
            return List.of();
        }

        Set<UUID> typeIds = policies.stream()
                .map(BookingPolicy::getResourceTypeId)
                .collect(Collectors.toSet());
        Map<UUID, ResourceType> typesById = resourceTypeRepository.findAllByIdIn(typeIds)
                .stream()
                .collect(Collectors.toMap(ResourceType::getId, Function.identity()));

        return policies.stream()
                .map(policy -> BookingPolicyResponse.from(policy, typesById.get(policy.getResourceTypeId())))
                .toList();
    }

    @Transactional(readOnly = true)
    public BookingPolicyResponse getPolicy(UUID tenantId, UUID venueId, UUID resourceTypeId) {
        UUID validTenantId = requireTenantId(tenantId);
        requireVenueInTenant(venueId, validTenantId);

        BookingPolicy policy = policyRepository
                .findByVenueIdAndResourceTypeIdAndTenantId(venueId, resourceTypeId, validTenantId)
                .orElseThrow(() -> new AppException(ErrorCode.POLICY_NOT_FOUND));
        ResourceType type = resourceTypeRepository.findById(resourceTypeId).orElse(null);
        return BookingPolicyResponse.from(policy, type);
    }

    @Transactional
    public BookingPolicyResponse upsertPolicy(
            UUID tenantId,
            UUID venueId,
            UUID resourceTypeId,
            UpsertBookingPolicyRequest request
    ) {
        UUID validTenantId = requireTenantId(tenantId);
        requireVenueInTenant(venueId, validTenantId);
        ResourceType resourceType = resourceTypeRepository.findAccessibleById(resourceTypeId, validTenantId)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_TYPE_NOT_FOUND));

        validatePolicyRequest(request);
        Map<String, Object> sanitizedExtra = sanitizeExtra(request.extra());

        BookingPolicy policy = policyRepository
                .findByVenueIdAndResourceTypeIdAndTenantId(venueId, resourceTypeId, validTenantId)
                .orElseGet(() -> BookingPolicy.builder()
                        .tenantId(validTenantId)
                        .venueId(venueId)
                        .resourceTypeId(resourceTypeId)
                        .build());

        policy.setRequireLogin(request.requireLogin() != null ? request.requireLogin() : policy.isRequireLogin());
        policy.setHoldMinutes(request.holdMinutes() != null ? request.holdMinutes() : BookingPolicy.DEFAULT_HOLD_MINUTES);
        policy.setMinDurationMinutes(request.minDurationMinutes());
        policy.setMaxDurationMinutes(request.maxDurationMinutes());
        policy.setMaxHoursPerWeek(request.maxHoursPerWeek());
        policy.setMinAdvanceMinutes(
                request.minAdvanceMinutes() != null ? request.minAdvanceMinutes() : BookingPolicy.DEFAULT_MIN_ADVANCE_MINUTES
        );
        policy.setMaxAdvanceDays(
                request.maxAdvanceDays() != null ? request.maxAdvanceDays() : BookingPolicy.DEFAULT_MAX_ADVANCE_DAYS
        );
        policy.setFreeCancelHours(
                request.freeCancelHours() != null ? request.freeCancelHours() : BookingPolicy.DEFAULT_FREE_CANCEL_HOURS
        );
        policy.setDepositPercent(
                request.depositPercent() != null ? request.depositPercent() : BookingPolicy.DEFAULT_DEPOSIT_PERCENT
        );
        policy.setExtra(sanitizedExtra);

        BookingPolicy saved = policyRepository.save(policy);
        return BookingPolicyResponse.from(saved, resourceType);
    }

    @Transactional
    public void deletePolicy(UUID tenantId, UUID venueId, UUID resourceTypeId) {
        UUID validTenantId = requireTenantId(tenantId);
        requireVenueInTenant(venueId, validTenantId);

        BookingPolicy policy = policyRepository
                .findByVenueIdAndResourceTypeIdAndTenantId(venueId, resourceTypeId, validTenantId)
                .orElseThrow(() -> new AppException(ErrorCode.POLICY_NOT_FOUND));
        policyRepository.delete(policy);
    }

    private void validatePolicyRequest(UpsertBookingPolicyRequest req) {
        if (req.holdMinutes() != null && (req.holdMinutes() < 1 || req.holdMinutes() > 60)) {
            throw new AppException(ErrorCode.INVALID_BOOKING_POLICY, "Thời gian giữ chỗ phải từ 1 đến 60 phút");
        }
        if (req.minDurationMinutes() != null && req.minDurationMinutes() <= 0) {
            throw new AppException(ErrorCode.INVALID_BOOKING_POLICY, "Thời lượng tối thiểu phải lớn hơn 0");
        }
        if (req.maxDurationMinutes() != null && req.maxDurationMinutes() <= 0) {
            throw new AppException(ErrorCode.INVALID_BOOKING_POLICY, "Thời lượng tối đa phải lớn hơn 0");
        }
        if (req.minDurationMinutes() != null
                && req.maxDurationMinutes() != null
                && req.minDurationMinutes() > req.maxDurationMinutes()) {
            throw new AppException(
                    ErrorCode.INVALID_BOOKING_POLICY,
                    "Thời lượng đặt tối thiểu không được lớn hơn thời lượng tối đa"
            );
        }
        if (req.maxHoursPerWeek() != null && req.maxHoursPerWeek().compareTo(BigDecimal.ZERO) <= 0) {
            throw new AppException(ErrorCode.INVALID_BOOKING_POLICY, "Số giờ đặt tối đa mỗi tuần phải lớn hơn 0");
        }
        if (req.minAdvanceMinutes() != null && req.minAdvanceMinutes() < 0) {
            throw new AppException(ErrorCode.INVALID_BOOKING_POLICY, "Thời gian đặt trước tối thiểu không được âm");
        }
        if (req.maxAdvanceDays() != null && req.maxAdvanceDays() <= 0) {
            throw new AppException(ErrorCode.INVALID_BOOKING_POLICY, "Số ngày đặt trước tối đa phải lớn hơn 0");
        }
        if (req.freeCancelHours() != null && req.freeCancelHours() < 0) {
            throw new AppException(ErrorCode.INVALID_BOOKING_POLICY, "Số giờ hủy miễn phí không được âm");
        }
        if (req.depositPercent() != null && (req.depositPercent() < 0 || req.depositPercent() > 100)) {
            throw new AppException(ErrorCode.INVALID_BOOKING_POLICY, "Tỷ lệ tiền cọc phải nằm trong khoảng 0–100%");
        }
    }

    private Map<String, Object> sanitizeExtra(Map<String, Object> rawExtra) {
        if (rawExtra == null || rawExtra.isEmpty()) {
            return new LinkedHashMap<>();
        }
        if (rawExtra.size() > MAX_EXTRA_KEYS) {
            throw new AppException(
                    ErrorCode.INVALID_BOOKING_POLICY,
                    "Cấu hình bổ sung chỉ hỗ trợ tối đa " + MAX_EXTRA_KEYS + " khóa"
            );
        }
        Map<String, Object> cleaned = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : rawExtra.entrySet()) {
            String key = entry.getKey() == null ? "" : entry.getKey().trim();
            if (key.isEmpty() || key.length() > 80) {
                throw new AppException(ErrorCode.INVALID_BOOKING_POLICY, "Khóa cấu hình bổ sung không hợp lệ");
            }
            cleaned.put(key, entry.getValue());
        }
        return cleaned;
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
}
