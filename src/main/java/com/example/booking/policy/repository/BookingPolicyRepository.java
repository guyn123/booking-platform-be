package com.example.booking.policy.repository;

import com.example.booking.policy.entity.BookingPolicy;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BookingPolicyRepository extends JpaRepository<BookingPolicy, UUID> {

    List<BookingPolicy> findAllByVenueIdAndTenantIdOrderByCreatedAtAsc(UUID venueId, UUID tenantId);

    List<BookingPolicy> findAllByVenueIdInOrderByCreatedAtAsc(Collection<UUID> venueIds);

    Optional<BookingPolicy> findByVenueIdAndResourceTypeIdAndTenantId(
            UUID venueId,
            UUID resourceTypeId,
            UUID tenantId
    );

    Optional<BookingPolicy> findByVenueIdAndResourceTypeId(UUID venueId, UUID resourceTypeId);

    boolean existsByResourceTypeId(UUID resourceTypeId);
}
