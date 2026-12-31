package com.example.booking.admin.service;

import com.example.booking.admin.dto.AdminPlanResponse;
import com.example.booking.admin.dto.CreateAdminPlanRequest;
import com.example.booking.admin.dto.UpdateAdminPlanRequest;
import com.example.booking.audit.service.AuditLogService;
import com.example.booking.common.exception.AppException;
import com.example.booking.common.exception.ErrorCode;
import com.example.booking.tenant.entity.Plan;
import com.example.booking.tenant.repository.PlanRepository;
import com.example.booking.tenant.repository.TenantRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Quản lý gói dịch vụ SaaS ({@code plan}) dành riêng cho {@code SUPER_ADMIN}.
 */
@Service
@RequiredArgsConstructor
public class AdminPlanService {

    private static final Pattern PLAN_CODE_PATTERN = Pattern.compile("^[A-Z0-9_]{2,32}$");

    private final PlanRepository planRepository;
    private final TenantRepository tenantRepository;
    private final AuditLogService auditLogService;
    private final Clock clock;

    @Transactional(readOnly = true)
    public List<AdminPlanResponse> listPlans() {
        List<Plan> plans = planRepository.findAllByOrderByPriceVndPerMonthAscCodeAsc();
        Map<String, Long> tenantCountByPlan = loadTenantCountsByPlan();
        return plans.stream()
                .map(p -> AdminPlanResponse.from(p, tenantCountByPlan.getOrDefault(p.getCode(), 0L)))
                .toList();
    }

    @Transactional
    public AdminPlanResponse createPlan(CreateAdminPlanRequest request) {
        String code = normalizeAndValidateCode(request.code());
        if (planRepository.existsById(code)) {
            throw new AppException(ErrorCode.PLAN_CODE_ALREADY_EXISTS);
        }
        validateLimits(request.maxResources(), request.priceVndPerMonth());

        boolean active = request.active() == null || request.active();
        Plan saved = planRepository.saveAndFlush(Plan.builder()
                .code(code)
                .name(request.name().trim())
                .maxResources(request.maxResources())
                .hasReports(Boolean.TRUE.equals(request.hasReports()))
                .priceVndPerMonth(request.priceVndPerMonth())
                .active(active)
                .createdAt(Instant.now(clock))
                .build());

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("name", saved.getName());
        detail.put("maxResources", saved.getMaxResources() == null ? "UNLIMITED" : saved.getMaxResources());
        detail.put("hasReports", saved.isHasReports());
        detail.put("priceVndPerMonth", saved.getPriceVndPerMonth());
        detail.put("active", saved.isActive());
        auditLogService.record(null, "PLAN_CREATED", "PLAN", saved.getCode(), detail);

        return AdminPlanResponse.from(saved, 0L);
    }

    @Transactional
    public AdminPlanResponse updatePlan(String rawCode, UpdateAdminPlanRequest request) {
        String code = normalizeCode(rawCode);
        Plan existing = planRepository.findById(code)
                .orElseThrow(() -> new AppException(ErrorCode.PLAN_NOT_FOUND));

        validateLimits(request.maxResources(), request.priceVndPerMonth());
        boolean nextActive = Boolean.TRUE.equals(request.active());

        if (Plan.FREE_CODE.equals(existing.getCode()) && !nextActive) {
            throw new AppException(
                    ErrorCode.PLAN_IN_USE,
                    "Không thể vô hiệu hóa gói mặc định FREE"
            );
        }

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("previousName", existing.getName());
        detail.put("name", request.name().trim());
        detail.put("previousMaxResources", existing.getMaxResources() == null ? "UNLIMITED" : existing.getMaxResources());
        detail.put("maxResources", request.maxResources() == null ? "UNLIMITED" : request.maxResources());
        detail.put("previousHasReports", existing.isHasReports());
        detail.put("hasReports", Boolean.TRUE.equals(request.hasReports()));
        detail.put("previousPriceVndPerMonth", existing.getPriceVndPerMonth());
        detail.put("priceVndPerMonth", request.priceVndPerMonth());
        detail.put("previousActive", existing.isActive());
        detail.put("active", nextActive);

        existing.setName(request.name().trim());
        existing.setMaxResources(request.maxResources());
        existing.setHasReports(Boolean.TRUE.equals(request.hasReports()));
        existing.setPriceVndPerMonth(request.priceVndPerMonth());
        existing.setActive(nextActive);

        Plan saved = planRepository.saveAndFlush(existing);
        auditLogService.record(null, "PLAN_UPDATED", "PLAN", saved.getCode(), detail);

        long tenantCount = tenantRepository.countByPlanCode(saved.getCode());
        return AdminPlanResponse.from(saved, tenantCount);
    }

    private Map<String, Long> loadTenantCountsByPlan() {
        Map<String, Long> counts = new HashMap<>();
        for (Object[] row : tenantRepository.countGroupedByPlanCode()) {
            if (row[0] != null) {
                counts.put(row[0].toString(), ((Number) row[1]).longValue());
            }
        }
        return counts;
    }

    private void validateLimits(Integer maxResources, Long priceVndPerMonth) {
        if (maxResources != null && maxResources <= 0) {
            throw new AppException(
                    ErrorCode.INVALID_PLAN_CONFIG,
                    "Số tài nguyên tối đa phải lớn hơn 0 hoặc để trống cho không giới hạn"
            );
        }
        if (priceVndPerMonth == null || priceVndPerMonth < 0) {
            throw new AppException(
                    ErrorCode.INVALID_PLAN_CONFIG,
                    "Giá gói dịch vụ mỗi tháng không được âm"
            );
        }
    }

    private String normalizeAndValidateCode(String rawCode) {
        String normalized = normalizeCode(rawCode);
        if (!PLAN_CODE_PATTERN.matcher(normalized).matches()) {
            throw new AppException(
                    ErrorCode.INVALID_PLAN_CONFIG,
                    "Mã gói phải dài 2–32 ký tự, chỉ gồm chữ in hoa, số và dấu gạch dưới"
            );
        }
        return normalized;
    }

    private String normalizeCode(String rawCode) {
        return rawCode == null ? "" : rawCode.trim().toUpperCase(Locale.ROOT);
    }
}
