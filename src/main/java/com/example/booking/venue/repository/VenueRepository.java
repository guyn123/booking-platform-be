package com.example.booking.venue.repository;

import com.example.booking.venue.entity.Venue;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface VenueRepository extends JpaRepository<Venue, UUID> {

    List<Venue> findAllByTenantIdOrderByCreatedAtAsc(UUID tenantId);

    Optional<Venue> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<Venue> findBySlugIgnoreCase(String slug);

    boolean existsBySlugIgnoreCase(String slug);

    boolean existsBySlugIgnoreCaseAndIdNot(String slug, UUID id);
}
