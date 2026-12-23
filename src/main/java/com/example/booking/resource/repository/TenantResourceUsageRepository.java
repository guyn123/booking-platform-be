package com.example.booking.resource.repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Đọc thống kê sử dụng tài nguyên so với hạn mức gói dịch vụ từ View {@code v_tenant_resource_usage}.
 */
@Repository
public class TenantResourceUsageRepository {

    public record TenantResourceUsage(
            UUID tenantId,
            String planCode,
            Integer maxResources,
            boolean hasReports,
            long activeResources
    ) {
        public Long remainingResources() {
            if (maxResources == null) {
                return null;
            }
            return Math.max(0L, maxResources - activeResources);
        }

        public boolean isLimitReached() {
            return maxResources != null && activeResources >= maxResources;
        }
    }

    @PersistenceContext
    private EntityManager entityManager;

    public Optional<TenantResourceUsage> findByTenantId(UUID tenantId) {
        if (tenantId == null) {
            return Optional.empty();
        }
        entityManager.flush();

        @SuppressWarnings("unchecked")
        List<Object[]> rows = entityManager.createNativeQuery("""
                        SELECT tenant_id, plan_code, max_resources, has_reports, active_resources
                        FROM v_tenant_resource_usage
                        WHERE tenant_id = :tenantId
                        """)
                .setParameter("tenantId", tenantId)
                .getResultList();

        if (rows.isEmpty()) {
            return Optional.empty();
        }

        Object[] row = rows.get(0);
        String planCode = row[1] == null ? null : row[1].toString();
        Integer maxResources = row[2] == null ? null : ((Number) row[2]).intValue();
        boolean hasReports = Boolean.TRUE.equals(row[3]);
        long activeResources = row[4] == null ? 0L : ((Number) row[4]).longValue();

        return Optional.of(new TenantResourceUsage(
                tenantId,
                planCode,
                maxResources,
                hasReports,
                activeResources
        ));
    }
}
