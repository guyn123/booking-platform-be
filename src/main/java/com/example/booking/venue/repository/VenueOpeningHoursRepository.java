package com.example.booking.venue.repository;

import com.example.booking.venue.entity.VenueOpeningHours;
import com.example.booking.venue.entity.VenueOpeningHoursId;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface VenueOpeningHoursRepository extends JpaRepository<VenueOpeningHours, VenueOpeningHoursId> {

    List<VenueOpeningHours> findAllByVenueIdAndTenantIdOrderByDayOfWeekAsc(UUID venueId, UUID tenantId);

    List<VenueOpeningHours> findAllByTenantIdOrderByVenueIdAscDayOfWeekAsc(UUID tenantId);

    List<VenueOpeningHours> findAllByVenueIdInOrderByDayOfWeekAsc(Collection<UUID> venueIds);

    void deleteAllByVenueIdAndTenantId(UUID venueId, UUID tenantId);
}
