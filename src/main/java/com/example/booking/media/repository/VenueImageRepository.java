package com.example.booking.media.repository;

import com.example.booking.media.entity.VenueImage;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface VenueImageRepository extends JpaRepository<VenueImage, UUID> {

    List<VenueImage> findAllByVenueIdOrderBySortOrderAscCreatedAtAsc(UUID venueId);

    List<VenueImage> findAllByVenueIdAndTenantIdOrderBySortOrderAscCreatedAtAsc(UUID venueId, UUID tenantId);

    List<VenueImage> findAllByVenueIdInOrderBySortOrderAscCreatedAtAsc(Collection<UUID> venueIds);

    Optional<VenueImage> findByIdAndVenueIdAndTenantId(UUID id, UUID venueId, UUID tenantId);

    long countByVenueIdAndTenantId(UUID venueId, UUID tenantId);
}
