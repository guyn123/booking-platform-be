package com.example.booking.admin.service;

import com.example.booking.admin.dto.*;
import com.example.booking.audit.entity.AuditLog;
import com.example.booking.audit.repository.AuditLogRepository;
import com.example.booking.audit.service.AuditLogService;
import com.example.booking.auth.entity.AppUser;
import com.example.booking.auth.entity.enums.UserRole;
import com.example.booking.auth.repository.AppUserRepository;
import com.example.booking.auth.repository.RefreshTokenRepository;
import com.example.booking.common.exception.AppException;
import com.example.booking.common.exception.ErrorCode;
import com.example.booking.discovery.util.VietnameseTextNormalizer;
import com.example.booking.resource.repository.TenantResourceUsageRepository;
import com.example.booking.tenant.entity.Plan;
import com.example.booking.tenant.entity.Tenant;
import com.example.booking.tenant.entity.enums.TenantStatus;
import com.example.booking.tenant.repository.PlanRepository;
import com.example.booking.tenant.repository.TenantRepository;
import com.example.booking.venue.entity.Venue;
import com.example.booking.venue.repository.VenueRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Quản trị tổ chức (Tenant): tra cứu, xem chi tiết, duyệt/khóa và chuyển đổi gói dịch vụ cho {@code SUPER_ADMIN}.
 */
@Service
@RequiredArgsConstructor
public class AdminTenantService {

    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_PAGE_SIZE = 100;

    private final TenantRepository tenantRepository;
    private final PlanRepository planRepository;
    private final AppUserRepository appUserRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final VenueRepository venueRepository;
    private final TenantResourceUsageRepository usageRepository;
    private final AuditLogRepository auditLogRepository;
    private final AuditLogService auditLogService;
    private final Clock clock;

    @Transactional(readOnly = true)
    public AdminPageResponse<AdminTenantSummaryResponse> listTenants(
            TenantStatus status,
            String planCode,
            String query,
            int page,
            int size
    ) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(MAX_PAGE_SIZE, Math.max(1, size <= 0 ? DEFAULT_PAGE_SIZE : size));

        List<Tenant> allTenants = tenantRepository.findAllByOrderByCreatedAtDesc();
        if (allTenants.isEmpty()) {
            return new AdminPageResponse<>(List.of(), safePage, safeSize, 0L, 0);
        }

        String normalizedPlan = trimToNull(planCode);
        String normalizedQuery = VietnameseTextNormalizer.normalize(query);

        List<Tenant> preFiltered = allTenants.stream()
                .filter(t -> status == null || t.getStatus() == status)
                .filter(t -> normalizedPlan == null || t.getPlanCode().equalsIgnoreCase(normalizedPlan))
                .toList();

        if (preFiltered.isEmpty()) {
            return new AdminPageResponse<>(List.of(), safePage, safeSize, 0L, 0);
        }

        // Batch-load owner info only when searching by keyword across owner name/email, otherwise after slicing
        List<Tenant> matchedTenants;
        Map<UUID, List<AppUser>> preloadedUsersByTenant = null;
        if (!normalizedQuery.isEmpty()) {
            List<UUID> candidateIds = preFiltered.stream().map(Tenant::getId).toList();
            preloadedUsersByTenant = appUserRepository.findAllByTenantIdIn(candidateIds)
                    .stream()
                    .filter(u -> u.getTenantId() != null)
                    .collect(Collectors.groupingBy(AppUser::getTenantId));

            Map<UUID, List<AppUser>> usersMap = preloadedUsersByTenant;
            matchedTenants = preFiltered.stream()
                    .filter(t -> matchesTenantKeyword(t, usersMap.getOrDefault(t.getId(), List.of()), normalizedQuery))
                    .toList();
        } else {
            matchedTenants = preFiltered;
        }

        long totalItems = matchedTenants.size();
        int totalPages = totalItems == 0 ? 0 : (int) Math.ceil((double) totalItems / safeSize);
        int fromIndex = safePage * safeSize;
        if (fromIndex >= matchedTenants.size()) {
            return new AdminPageResponse<>(List.of(), safePage, safeSize, totalItems, totalPages);
        }
        int toIndex = Math.min(fromIndex + safeSize, matchedTenants.size());
        List<Tenant> pageTenants = matchedTenants.subList(fromIndex, toIndex);

        List<AdminTenantSummaryResponse> items = enrichTenantsBatch(pageTenants, preloadedUsersByTenant);
        return new AdminPageResponse<>(items, safePage, safeSize, totalItems, totalPages);
    }

    @Transactional(readOnly = true)
    public AdminTenantDetailResponse getTenantDetail(UUID tenantId) {
        Tenant tenant = tenantRepository.findById(tenantId)
                .orElseThrow(() -> new AppException(ErrorCode.TENANT_NOT_FOUND));

        List<AppUser> members = appUserRepository.findAllByTenantIdOrderByCreatedAtAsc(tenant.getId());
        Map<UUID, List<AppUser>> membersMap = Map.of(tenant.getId(), members);
        AdminTenantSummaryResponse summary = enrichTenantsBatch(List.of(tenant), membersMap).get(0);

        List<Venue> venues = venueRepository.findAllByTenantIdOrderByCreatedAtAsc(tenant.getId());
        List<AdminTenantDetailResponse.TenantVenueBrief> venueBriefs = venues.stream()
                .map(v -> new AdminTenantDetailResponse.TenantVenueBrief(
                        v.getId(),
                        v.getName(),
                        v.getSlug(),
                        v.getCity(),
                        v.getDistrict(),
                        v.getStatus(),
                        v.getCreatedAt()
                ))
                .toList();

        List<AdminTenantDetailResponse.TenantMemberBrief> memberBriefs = members.stream()
                .map(m -> new AdminTenantDetailResponse.TenantMemberBrief(
                        m.getId(),
                        m.getFullName(),
                        m.getEmail(),
                        m.getPhone(),
                        m.getRole(),
                        m.getStatus(),
                        m.getLastLoginAt(),
                        m.getCreatedAt()
                ))
                .toList();

        List<AuditLog> rawLogs = auditLogRepository.findTop20ByTenantIdOrderByCreatedAtDescIdDesc(tenant.getId());
        Map<UUID, AppUser> actorById = loadActorsMap(rawLogs);
        List<AdminAuditLogItemResponse> recentLogs = rawLogs.stream()
                .map(log -> {
                    AppUser actor = log.getActorUserId() == null ? null : actorById.get(log.getActorUserId());
                    return AdminAuditLogItemResponse.from(
                            log,
                            tenant.getName(),
                            actor == null ? null : actor.getFullName(),
                            actor == null ? null : actor.getEmail()
                    );
                })
                .toList();

        return new AdminTenantDetailResponse(summary, venueBriefs, memberBriefs, recentLogs);
    }

    @Transactional
    public AdminTenantSummaryResponse updateTenantStatus(UUID tenantId, UpdateTenantStatusRequest request) {
        Tenant tenant = tenantRepository.findByIdForUpdate(tenantId)
                .orElseThrow(() -> new AppException(ErrorCode.TENANT_NOT_FOUND));

        TenantStatus previousStatus = tenant.getStatus();
        TenantStatus nextStatus = request.status();
        String trimmedReason = trimToNull(request.suspendedReason());

        if (nextStatus == TenantStatus.SUSPENDED && trimmedReason == null) {
            throw new AppException(
                    ErrorCode.VALIDATION_ERROR,
                    "Vui lòng nhập lý do khi tạm ngưng hoạt động tổ chức"
            );
        }

        tenant.setStatus(nextStatus);
        if (nextStatus == TenantStatus.SUSPENDED) {
            tenant.setSuspendedReason(trimmedReason);
        } else if (nextStatus == TenantStatus.ACTIVE) {
            tenant.setSuspendedReason(null);
        } else {
            tenant.setSuspendedReason(trimmedReason);
        }

        Tenant saved = tenantRepository.saveAndFlush(tenant);
        int revokedSessions = 0;
        if (nextStatus == TenantStatus.SUSPENDED) {
            revokedSessions = refreshTokenRepository.revokeAllActiveByTenantId(saved.getId(), Instant.now(clock));
        }

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("tenantName", saved.getName());
        detail.put("fromStatus", previousStatus.name());
        detail.put("toStatus", nextStatus.name());
        if (saved.getSuspendedReason() != null) {
            detail.put("suspendedReason", saved.getSuspendedReason());
        }
        if (revokedSessions > 0) {
            detail.put("revokedSessions", revokedSessions);
        }
        auditLogService.record(saved.getId(), "TENANT_STATUS_UPDATED", "TENANT", saved.getId().toString(), detail);

        return enrichTenantsBatch(List.of(saved), null).get(0);
    }

    @Transactional
    public AdminTenantSummaryResponse updateTenantPlan(UUID tenantId, UpdateTenantPlanRequest request) {
        Tenant tenant = tenantRepository.findByIdForUpdate(tenantId)
                .orElseThrow(() -> new AppException(ErrorCode.TENANT_NOT_FOUND));

        String nextPlanCode = request.planCode().trim().toUpperCase(Locale.ROOT);
        Plan targetPlan = planRepository.findById(nextPlanCode)
                .orElseThrow(() -> new AppException(ErrorCode.PLAN_NOT_FOUND));

        if (!targetPlan.isActive() && !targetPlan.getCode().equalsIgnoreCase(tenant.getPlanCode())) {
            throw new AppException(
                    ErrorCode.INVALID_PLAN_CONFIG,
                    "Gói dịch vụ " + targetPlan.getCode() + " hiện đang tạm ngưng, không thể gán mới"
            );
        }

        String previousPlanCode = tenant.getPlanCode();
        Instant previousExpiresAt = tenant.getPlanExpiresAt();

        tenant.setPlanCode(targetPlan.getCode());
        tenant.setPlanExpiresAt(request.planExpiresAt());
        Tenant saved = tenantRepository.saveAndFlush(tenant);

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("tenantName", saved.getName());
        detail.put("fromPlanCode", previousPlanCode);
        detail.put("toPlanCode", saved.getPlanCode());
        if (previousExpiresAt != null) {
            detail.put("previousPlanExpiresAt", previousExpiresAt.toString());
        }
        if (saved.getPlanExpiresAt() != null) {
            detail.put("planExpiresAt", saved.getPlanExpiresAt().toString());
        }
        auditLogService.record(saved.getId(), "TENANT_PLAN_UPDATED", "TENANT", saved.getId().toString(), detail);

        return enrichTenantsBatch(List.of(saved), null).get(0);
    }

    private List<AdminTenantSummaryResponse> enrichTenantsBatch(
            List<Tenant> tenants,
            Map<UUID, List<AppUser>> preloadedUsersByTenant
    ) {
        if (tenants.isEmpty()) {
            return List.of();
        }
        List<UUID> tenantIds = tenants.stream().map(Tenant::getId).toList();

        Map<String, Plan> plansByCode = planRepository.findAll().stream()
                .collect(Collectors.toMap(Plan::getCode, Function.identity(), (a, b) -> a));

        Map<UUID, List<AppUser>> usersByTenant = preloadedUsersByTenant != null
                ? preloadedUsersByTenant
                : appUserRepository.findAllByTenantIdIn(tenantIds)
                        .stream()
                        .filter(u -> u.getTenantId() != null)
                        .collect(Collectors.groupingBy(AppUser::getTenantId));

        Map<UUID, Long> venueCountByTenant = new HashMap<>();
        for (Object[] row : venueRepository.countGroupedByTenantIds(tenantIds)) {
            if (row[0] instanceof UUID tid) {
                venueCountByTenant.put(tid, ((Number) row[1]).longValue());
            }
        }

        Map<UUID, TenantResourceUsageRepository.TenantResourceUsage> usageByTenant =
                usageRepository.findAllByTenantIds(tenantIds);

        List<AdminTenantSummaryResponse> results = new ArrayList<>(tenants.size());
        for (Tenant t : tenants) {
            Plan plan = plansByCode.get(t.getPlanCode());
            List<AppUser> members = usersByTenant.getOrDefault(t.getId(), List.of());
            AppUser owner = members.stream()
                    .filter(u -> u.getRole() == UserRole.OWNER)
                    .findFirst()
                    .orElse(null);
            long staffCount = members.stream()
                    .filter(u -> u.getRole() == UserRole.STAFF)
                    .count();
            TenantResourceUsageRepository.TenantResourceUsage usage = usageByTenant.get(t.getId());

            long activeResources = usage == null ? 0L : usage.activeResources();
            Integer maxResources = usage != null
                    ? usage.maxResources()
                    : (plan == null ? null : plan.getMaxResources());
            boolean hasReports = usage != null
                    ? usage.hasReports()
                    : (plan != null && plan.isHasReports());

            results.add(new AdminTenantSummaryResponse(
                    t.getId(),
                    t.getName(),
                    t.getStatus(),
                    t.getPlanCode(),
                    plan == null ? t.getPlanCode() : plan.getName(),
                    t.getPlanExpiresAt(),
                    t.getSuspendedReason(),
                    owner == null ? null : owner.getFullName(),
                    owner == null ? null : owner.getEmail(),
                    owner == null ? null : owner.getPhone(),
                    venueCountByTenant.getOrDefault(t.getId(), 0L),
                    staffCount,
                    activeResources,
                    maxResources,
                    hasReports,
                    t.getCreatedAt(),
                    t.getUpdatedAt()
            ));
        }
        return results;
    }

    private boolean matchesTenantKeyword(Tenant tenant, List<AppUser> members, String normalizedQuery) {
        if (VietnameseTextNormalizer.normalize(tenant.getName()).contains(normalizedQuery)) {
            return true;
        }
        if (tenant.getPlanCode() != null
                && tenant.getPlanCode().toLowerCase(Locale.ROOT).contains(normalizedQuery)) {
            return true;
        }
        for (AppUser m : members) {
            if (VietnameseTextNormalizer.normalize(m.getFullName()).contains(normalizedQuery)) {
                return true;
            }
            if (m.getEmail() != null && m.getEmail().toLowerCase(Locale.ROOT).contains(normalizedQuery)) {
                return true;
            }
            if (m.getPhone() != null && m.getPhone().contains(normalizedQuery)) {
                return true;
            }
        }
        return false;
    }

    private Map<UUID, AppUser> loadActorsMap(List<AuditLog> logs) {
        Set<UUID> actorIds = logs.stream()
                .map(AuditLog::getActorUserId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (actorIds.isEmpty()) {
            return Map.of();
        }
        return appUserRepository.findAllById(actorIds).stream()
                .collect(Collectors.toMap(AppUser::getId, Function.identity(), (a, b) -> a));
    }

    private static String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
