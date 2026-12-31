package com.example.booking.resource.repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Repository;

import java.nio.ByteBuffer;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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

    public Map<UUID, TenantResourceUsage> findAllByTenantIds(Collection<UUID> tenantIds) {
        if (tenantIds == null || tenantIds.isEmpty()) {
            return Collections.emptyMap();
        }
        entityManager.flush();

        @SuppressWarnings("unchecked")
        List<Object[]> rows = entityManager.createNativeQuery("""
                        SELECT tenant_id, plan_code, max_resources, has_reports, active_resources
                        FROM v_tenant_resource_usage
                        WHERE tenant_id IN (:tenantIds)
                        """)
                .setParameter("tenantIds", tenantIds)
                .getResultList();

        Map<UUID, TenantResourceUsage> result = new LinkedHashMap<>();
        for (Object[] row : rows) {
            UUID tid = toUuid(row[0]);
            String planCode = row[1] == null ? null : row[1].toString();
            Integer maxResources = row[2] == null ? null : ((Number) row[2]).intValue();
            boolean hasReports = Boolean.TRUE.equals(row[3]);
            long activeResources = row[4] == null ? 0L : ((Number) row[4]).longValue();
            result.put(tid, new TenantResourceUsage(tid, planCode, maxResources, hasReports, activeResources));
        }
        return result;
    }

    private static UUID toUuid(Object raw) {
        if (raw instanceof UUID u) {
            return u;
        }
        if (raw instanceof byte[] bytes && bytes.length == 16) {
            ByteBuffer buffer = ByteBuffer.wrap(bytes);
            return new UUID(buffer.getLong(), buffer.getLong());
        }
        return UUID.fromString(raw.toString());
    }
}
