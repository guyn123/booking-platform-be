package com.example.booking.pricing.repository;

import com.example.booking.pricing.entity.PricingRule;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PricingRuleRepository extends JpaRepository<PricingRule, UUID> {

    @Query("""
            SELECT pr FROM PricingRule pr
            WHERE pr.venueId = :venueId
              AND pr.tenantId = :tenantId
              AND (:activeOnly = FALSE OR pr.active = TRUE)
            ORDER BY pr.priority DESC, pr.startTime ASC, pr.name ASC
            """)
    List<PricingRule> findAllInVenueBase(
            @Param("venueId") UUID venueId,
            @Param("tenantId") UUID tenantId,
            @Param("activeOnly") boolean activeOnly
    );

    default List<PricingRule> findAllInVenue(
            UUID venueId,
            UUID tenantId,
            UUID resourceTypeId,
            UUID resourceId,
            boolean activeOnly
    ) {
        List<PricingRule> rules = findAllInVenueBase(venueId, tenantId, activeOnly);
        if (resourceTypeId == null && resourceId == null) {
            return rules;
        }
        return rules.stream()
                .filter(rule -> resourceTypeId == null || resourceTypeId.equals(rule.getResourceTypeId()))
                .filter(rule -> resourceId == null || resourceId.equals(rule.getResourceId()))
                .toList();
    }

    List<PricingRule> findAllByVenueIdAndActiveTrue(UUID venueId);

    List<PricingRule> findAllByVenueIdInAndActiveTrue(Collection<UUID> venueIds);

    Optional<PricingRule> findByIdAndVenueIdAndTenantId(UUID id, UUID venueId, UUID tenantId);

    boolean existsByResourceTypeId(UUID resourceTypeId);
}
