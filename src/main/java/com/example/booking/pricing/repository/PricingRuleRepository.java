package com.example.booking.pricing.repository;

import com.example.booking.pricing.entity.PricingRule;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PricingRuleRepository extends JpaRepository<PricingRule, UUID> {

    @Query("""
            SELECT pr FROM PricingRule pr
            WHERE pr.venueId = :venueId
              AND pr.tenantId = :tenantId
              AND (:resourceTypeId IS NULL OR pr.resourceTypeId = :resourceTypeId)
              AND (:resourceId IS NULL OR pr.resourceId = :resourceId)
              AND (:activeOnly = FALSE OR pr.active = TRUE)
            ORDER BY pr.priority DESC, pr.startTime ASC, pr.name ASC
            """)
    List<PricingRule> findAllInVenue(
            @Param("venueId") UUID venueId,
            @Param("tenantId") UUID tenantId,
            @Param("resourceTypeId") UUID resourceTypeId,
            @Param("resourceId") UUID resourceId,
            @Param("activeOnly") boolean activeOnly
    );

    List<PricingRule> findAllByVenueIdAndActiveTrue(UUID venueId);

    Optional<PricingRule> findByIdAndVenueIdAndTenantId(UUID id, UUID venueId, UUID tenantId);
}
