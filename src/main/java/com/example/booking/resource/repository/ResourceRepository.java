package com.example.booking.resource.repository;

import com.example.booking.resource.entity.Resource;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ResourceRepository extends JpaRepository<Resource, UUID> {

    @Query("""
            SELECT r FROM Resource r
            WHERE r.venueId = :venueId
              AND r.tenantId = :tenantId
              AND (:resourceTypeId IS NULL OR r.resourceTypeId = :resourceTypeId)
              AND (:activeOnly = FALSE OR r.active = TRUE)
            ORDER BY r.sortOrder ASC, r.name ASC
            """)
    List<Resource> findAllInVenue(
            @Param("venueId") UUID venueId,
            @Param("tenantId") UUID tenantId,
            @Param("resourceTypeId") UUID resourceTypeId,
            @Param("activeOnly") boolean activeOnly
    );

    Optional<Resource> findByIdAndVenueIdAndTenantId(UUID id, UUID venueId, UUID tenantId);

    boolean existsByVenueIdAndNameIgnoreCase(UUID venueId, String name);

    boolean existsByVenueIdAndNameIgnoreCaseAndIdNot(UUID venueId, String name, UUID id);

    boolean existsByResourceTypeId(UUID resourceTypeId);
}
