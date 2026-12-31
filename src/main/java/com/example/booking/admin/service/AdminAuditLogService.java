package com.example.booking.admin.service;

import com.example.booking.admin.dto.AdminAuditLogItemResponse;
import com.example.booking.admin.dto.AdminAuditLogPageResponse;
import com.example.booking.audit.entity.AuditLog;
import com.example.booking.audit.repository.AuditLogRepository;
import com.example.booking.auth.entity.AppUser;
import com.example.booking.auth.repository.AppUserRepository;
import com.example.booking.common.exception.AppException;
import com.example.booking.common.exception.ErrorCode;
import com.example.booking.tenant.entity.Tenant;
import com.example.booking.tenant.repository.TenantRepository;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Tra cứu nhật ký kiểm toán ({@code audit_log}) có phân trang và lọc đa điều kiện dành cho {@code SUPER_ADMIN}.
 */
@Service
@RequiredArgsConstructor
public class AdminAuditLogService {

    private static final int DEFAULT_PAGE_SIZE = 25;
    private static final int MAX_PAGE_SIZE = 100;
    private static final ZoneId DEFAULT_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final AuditLogRepository auditLogRepository;
    private final AppUserRepository appUserRepository;
    private final TenantRepository tenantRepository;

    @Transactional(readOnly = true)
    public AdminAuditLogPageResponse listAuditLogs(
            String action,
            String targetType,
            String actorRole,
            UUID tenantId,
            String query,
            LocalDate fromDate,
            LocalDate toDate,
            int page,
            int size
    ) {
        if (fromDate != null && toDate != null && fromDate.isAfter(toDate)) {
            throw new AppException(ErrorCode.VALIDATION_ERROR, "Ngày bắt đầu không được lớn hơn ngày kết thúc");
        }

        int safePage = Math.max(0, page);
        int safeSize = Math.min(MAX_PAGE_SIZE, Math.max(1, size <= 0 ? DEFAULT_PAGE_SIZE : size));
        Pageable pageable = PageRequest.of(
                safePage,
                safeSize,
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"))
        );

        String normalizedAction = trimToNull(action);
        String normalizedTargetType = trimToNull(targetType);
        String normalizedRole = trimToNull(actorRole);
        String normalizedQuery = trimToNull(query);
        Instant rangeStart = fromDate == null ? null : fromDate.atStartOfDay(DEFAULT_ZONE).toInstant();
        Instant rangeEndExclusive = toDate == null ? null : toDate.plusDays(1).atStartOfDay(DEFAULT_ZONE).toInstant();

        Specification<AuditLog> spec = (root, cq, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (normalizedAction != null) {
                predicates.add(cb.equal(cb.upper(root.get("action")), normalizedAction.toUpperCase(Locale.ROOT)));
            }
            if (normalizedTargetType != null) {
                predicates.add(cb.equal(cb.upper(root.get("targetType")), normalizedTargetType.toUpperCase(Locale.ROOT)));
            }
            if (normalizedRole != null) {
                predicates.add(cb.equal(cb.upper(root.get("actorRole")), normalizedRole.toUpperCase(Locale.ROOT)));
            }
            if (tenantId != null) {
                predicates.add(cb.equal(root.get("tenantId"), tenantId));
            }
            if (rangeStart != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), rangeStart));
            }
            if (rangeEndExclusive != null) {
                predicates.add(cb.lessThan(root.get("createdAt"), rangeEndExclusive));
            }
            if (normalizedQuery != null) {
                // Only apply LOWER() on text columns (never on PostgreSQL inet column ip)
                String pattern = "%" + normalizedQuery.toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("action")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("targetType"), "")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("targetId"), "")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("actorRole"), "")), pattern)
                ));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        Page<AuditLog> pageResult = auditLogRepository.findAll(spec, pageable);
        List<AuditLog> logs = pageResult.getContent();

        Set<UUID> actorIds = logs.stream()
                .map(AuditLog::getActorUserId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<UUID, AppUser> actorsById = actorIds.isEmpty()
                ? Map.of()
                : appUserRepository.findAllById(actorIds).stream()
                        .collect(Collectors.toMap(AppUser::getId, Function.identity(), (a, b) -> a));

        Set<UUID> tenantIds = logs.stream()
                .map(AuditLog::getTenantId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<UUID, Tenant> tenantsById = tenantIds.isEmpty()
                ? Map.of()
                : tenantRepository.findAllById(tenantIds).stream()
                        .collect(Collectors.toMap(Tenant::getId, Function.identity(), (a, b) -> a));

        List<AdminAuditLogItemResponse> items = logs.stream()
                .map(log -> {
                    Tenant tenant = log.getTenantId() == null ? null : tenantsById.get(log.getTenantId());
                    AppUser actor = log.getActorUserId() == null ? null : actorsById.get(log.getActorUserId());
                    return AdminAuditLogItemResponse.from(
                            log,
                            tenant == null ? null : tenant.getName(),
                            actor == null ? null : actor.getFullName(),
                            actor == null ? null : actor.getEmail()
                    );
                })
                .toList();

        return new AdminAuditLogPageResponse(
                items,
                pageResult.getNumber(),
                pageResult.getSize(),
                pageResult.getTotalElements(),
                pageResult.getTotalPages(),
                auditLogRepository.findDistinctActions(),
                auditLogRepository.findDistinctTargetTypes()
        );
    }

    private static String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
