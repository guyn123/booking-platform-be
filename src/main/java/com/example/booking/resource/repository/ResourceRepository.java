package com.example.booking.resource.repository;

import com.example.booking.resource.entity.Resource;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ResourceRepository extends JpaRepository<Resource, UUID> {

    @Query("""
            SELECT r FROM Resource r
            WHERE r.venueId = :venueId
              AND r.tenantId = :tenantId
              AND (:activeOnly = FALSE OR r.active = TRUE)
            ORDER BY r.sortOrder ASC, r.name ASC
            """)
    List<Resource> findAllInVenueWithoutTypeFilter(
            @Param("venueId") UUID venueId,
            @Param("tenantId") UUID tenantId,
            @Param("activeOnly") boolean activeOnly
    );

    @Query("""
            SELECT r FROM Resource r
            WHERE r.venueId = :venueId
              AND r.tenantId = :tenantId
              AND r.resourceTypeId = :resourceTypeId
              AND (:activeOnly = FALSE OR r.active = TRUE)
            ORDER BY r.sortOrder ASC, r.name ASC
            """)
    List<Resource> findAllInVenueByType(
            @Param("venueId") UUID venueId,
            @Param("tenantId") UUID tenantId,
            @Param("resourceTypeId") UUID resourceTypeId,
            @Param("activeOnly") boolean activeOnly
    );

    default List<Resource> findAllInVenue(
            UUID venueId,
            UUID tenantId,
            UUID resourceTypeId,
            boolean activeOnly
    ) {
        if (resourceTypeId == null) {
            return findAllInVenueWithoutTypeFilter(venueId, tenantId, activeOnly);
        }
        return findAllInVenueByType(venueId, tenantId, resourceTypeId, activeOnly);
    }

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM Resource r WHERE r.id = :id")
    Optional<Resource> findByIdForUpdate(@Param("id") UUID id);

    Optional<Resource> findByIdAndVenueIdAndTenantId(UUID id, UUID venueId, UUID tenantId);

    boolean existsByVenueIdAndNameIgnoreCase(UUID venueId, String name);

    boolean existsByVenueIdAndNameIgnoreCaseAndIdNot(UUID venueId, String name, UUID id);

    boolean existsByResourceTypeId(UUID resourceTypeId);

    long countByActiveTrue();

    @Query("SELECT r.resourceTypeId, COUNT(r) FROM Resource r WHERE r.resourceTypeId IN :typeIds GROUP BY r.resourceTypeId")
    List<Object[]> countGroupedByResourceTypeIds(@Param("typeIds") Collection<UUID> typeIds);

    List<Resource> findAllByVenueIdInAndActiveTrueOrderBySortOrderAscNameAsc(Collection<UUID> venueIds);

    List<Resource> findAllByVenueIdInAndTenantIdOrderBySortOrderAscNameAsc(Collection<UUID> venueIds, UUID tenantId);
}
