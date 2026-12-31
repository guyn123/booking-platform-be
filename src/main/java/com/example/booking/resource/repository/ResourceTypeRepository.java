package com.example.booking.resource.repository;

import com.example.booking.resource.entity.ResourceType;
import com.example.booking.resource.entity.enums.ResourceCategory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ResourceTypeRepository extends JpaRepository<ResourceType, UUID> {

    @Query("""
            SELECT rt FROM ResourceType rt
            WHERE (rt.tenantId IS NULL OR rt.tenantId = :tenantId)
              AND (:includeInactive = TRUE OR rt.active = TRUE)
            ORDER BY rt.sortOrder ASC, rt.name ASC
            """)
    List<ResourceType> findAllForTenant(
            @Param("tenantId") UUID tenantId,
            @Param("includeInactive") boolean includeInactive
    );

    @Query("""
            SELECT rt FROM ResourceType rt
            WHERE (rt.tenantId IS NULL OR rt.tenantId = :tenantId)
              AND rt.category = :category
              AND (:includeInactive = TRUE OR rt.active = TRUE)
            ORDER BY rt.sortOrder ASC, rt.name ASC
            """)
    List<ResourceType> findAllForTenantByCategory(
            @Param("tenantId") UUID tenantId,
            @Param("category") ResourceCategory category,
            @Param("includeInactive") boolean includeInactive
    );

    default List<ResourceType> findAllAvailableForTenant(
            UUID tenantId,
            ResourceCategory category,
            boolean includeInactive
    ) {
        if (category == null) {
            return findAllForTenant(tenantId, includeInactive);
        }
        return findAllForTenantByCategory(tenantId, category, includeInactive);
    }

    @Query("""
            SELECT rt FROM ResourceType rt
            WHERE rt.id = :id
              AND (rt.tenantId IS NULL OR rt.tenantId = :tenantId)
            """)
    Optional<ResourceType> findAccessibleById(
            @Param("id") UUID id,
            @Param("tenantId") UUID tenantId
    );

    Optional<ResourceType> findByIdAndTenantId(UUID id, UUID tenantId);

    boolean existsByTenantIdAndCodeIgnoreCase(UUID tenantId, String code);

    boolean existsByTenantIdAndCodeIgnoreCaseAndIdNot(UUID tenantId, String code, UUID id);

    List<ResourceType> findAllByIdIn(Collection<UUID> ids);

    List<ResourceType> findAllByTenantIdIsNullAndActiveTrueOrderBySortOrderAscNameAsc();

    List<ResourceType> findAllByTenantIdIsNullOrderBySortOrderAscNameAsc();

    List<ResourceType> findAllByTenantIdIsNullAndCategoryOrderBySortOrderAscNameAsc(ResourceCategory category);

    Optional<ResourceType> findByIdAndTenantIdIsNull(UUID id);

    boolean existsByTenantIdIsNullAndCodeIgnoreCase(String code);

    boolean existsByTenantIdIsNullAndCodeIgnoreCaseAndIdNot(String code, UUID id);

    long countByTenantIdIsNull();
}
