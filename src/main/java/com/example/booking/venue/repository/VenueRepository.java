package com.example.booking.venue.repository;

import com.example.booking.venue.entity.Venue;
import com.example.booking.venue.entity.enums.VenueStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface VenueRepository extends JpaRepository<Venue, UUID> {

    List<Venue> findAllByTenantIdOrderByCreatedAtAsc(UUID tenantId);

    Optional<Venue> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<Venue> findBySlugIgnoreCase(String slug);

    boolean existsBySlugIgnoreCase(String slug);

    boolean existsBySlugIgnoreCaseAndIdNot(String slug, UUID id);

    long countByStatus(VenueStatus status);

    @Query("SELECT v.tenantId, COUNT(v) FROM Venue v WHERE v.tenantId IN :tenantIds GROUP BY v.tenantId")
    List<Object[]> countGroupedByTenantIds(@Param("tenantIds") Collection<UUID> tenantIds);

    @Query("""
            SELECT v FROM Venue v
            JOIN com.example.booking.tenant.entity.Tenant t ON t.id = v.tenantId
            WHERE v.status = com.example.booking.venue.entity.enums.VenueStatus.ACTIVE
              AND t.status = com.example.booking.tenant.entity.enums.TenantStatus.ACTIVE
            ORDER BY v.createdAt DESC, v.name ASC
            """)
    List<Venue> findAllActivePublicVenues();
}
