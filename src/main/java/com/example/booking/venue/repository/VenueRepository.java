package com.example.booking.venue.repository;

import com.example.booking.venue.entity.Venue;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface VenueRepository extends JpaRepository<Venue, UUID> {

    List<Venue> findAllByTenantIdOrderByCreatedAtAsc(UUID tenantId);

    Optional<Venue> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<Venue> findBySlugIgnoreCase(String slug);

    boolean existsBySlugIgnoreCase(String slug);

    boolean existsBySlugIgnoreCaseAndIdNot(String slug, UUID id);

    @Query("""
            SELECT v FROM Venue v
            JOIN com.example.booking.tenant.entity.Tenant t ON t.id = v.tenantId
            WHERE v.status = com.example.booking.venue.entity.enums.VenueStatus.ACTIVE
              AND t.status = com.example.booking.tenant.entity.enums.TenantStatus.ACTIVE
            ORDER BY v.createdAt DESC, v.name ASC
            """)
    List<Venue> findAllActivePublicVenues();
}
