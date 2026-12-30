package com.example.booking.venue.service;

import com.example.booking.booking.entity.Booking;
import com.example.booking.booking.repository.BookingRepository;
import com.example.booking.common.exception.AppException;
import com.example.booking.common.exception.ErrorCode;
import com.example.booking.media.dto.VenueImageResponse;
import com.example.booking.media.service.VenueImageService;
import com.example.booking.policy.entity.BookingPolicy;
import com.example.booking.policy.repository.BookingPolicyRepository;
import com.example.booking.pricing.dto.PriceCalculationResult;
import com.example.booking.pricing.entity.PricingRule;
import com.example.booking.pricing.repository.PricingRuleRepository;
import com.example.booking.pricing.service.PricingCalculatorService;
import com.example.booking.resource.entity.Resource;
import com.example.booking.resource.entity.ResourceType;
import com.example.booking.resource.repository.ResourceRepository;
import com.example.booking.resource.repository.ResourceTypeRepository;
import com.example.booking.tenant.entity.Tenant;
import com.example.booking.tenant.entity.enums.TenantStatus;
import com.example.booking.tenant.repository.TenantRepository;
import com.example.booking.venue.dto.*;
import com.example.booking.venue.entity.Venue;
import com.example.booking.venue.entity.VenueOpeningHours;
import com.example.booking.venue.entity.enums.VenueStatus;
import com.example.booking.venue.repository.VenueOpeningHoursRepository;
import com.example.booking.venue.repository.VenueRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PublicVenueService {

    private final VenueRepository venueRepository;
    private final TenantRepository tenantRepository;
    private final VenueOpeningHoursRepository openingHoursRepository;
    private final ResourceRepository resourceRepository;
    private final ResourceTypeRepository resourceTypeRepository;
    private final BookingPolicyRepository bookingPolicyRepository;
    private final PricingRuleRepository pricingRuleRepository;
    private final BookingRepository bookingRepository;
    private final VenueImageService venueImageService;
    private final PricingCalculatorService pricingCalculatorService;
    private final AvailabilitySlotBuilder availabilitySlotBuilder;
    private final Clock clock;

    public PublicVenueDetailResponse getPublicVenueBySlug(String slug) {
        Venue venue = resolveActivePublicVenue(slug);
        UUID venueId = venue.getId();
        UUID tenantId = venue.getTenantId();
        ZoneId venueZone = resolveZone(venue);
        LocalDate todayInVenueZone = Instant.now(clock).atZone(venueZone).toLocalDate();

        List<OpeningHoursResponse> openingHours = openingHoursRepository
                .findAllByVenueIdAndTenantIdOrderByDayOfWeekAsc(venueId, tenantId)
                .stream()
                .map(OpeningHoursResponse::from)
                .toList();

        List<Resource> activeResources = resourceRepository.findAllInVenue(venueId, tenantId, null, true);
        Map<UUID, ResourceType> typesById = loadResourceTypesById(activeResources);
        Map<UUID, BookingPolicy> policiesByTypeId = loadPoliciesByTypeId(venueId, tenantId);
        List<PricingRule> activeRules = pricingRuleRepository.findAllByVenueIdAndActiveTrue(venueId);
        List<VenueImageResponse> allVenueImages = venueImageService.listPublicImagesForVenue(venueId);
        Map<UUID, List<VenueImageResponse>> imagesByResourceId = new LinkedHashMap<>();
        for (VenueImageResponse img : allVenueImages) {
            if (img.resourceId() != null) {
                imagesByResourceId.computeIfAbsent(img.resourceId(), k -> new ArrayList<>()).add(img);
            }
        }

        List<PricingRule> currentRules = activeRules.stream()
                .filter(rule -> rule.getValidTo() == null || !rule.getValidTo().isBefore(todayInVenueZone))
                .toList();

        Map<UUID, Long> countByTypeId = activeResources.stream()
                .collect(Collectors.groupingBy(Resource::getResourceTypeId, Collectors.counting()));

        List<PublicResourceTypeSummary> resourceTypeSummaries = typesById.values().stream()
                .sorted(Comparator.comparingInt(ResourceType::getSortOrder).thenComparing(ResourceType::getName))
                .map(type -> new PublicResourceTypeSummary(
                        type.getId(),
                        type.getCode(),
                        type.getName(),
                        type.getCategory(),
                        type.getIcon(),
                        type.getSlotMinutes(),
                        countByTypeId.getOrDefault(type.getId(), 0L).intValue(),
                        PublicBookingPolicySummary.fromOrDefault(policiesByTypeId.get(type.getId()))
                ))
                .toList();

        List<PublicResourceResponse> resourceResponses = new ArrayList<>(activeResources.size());
        Long venueMinPrice = null;
        Long venueMaxPrice = null;

        for (Resource resource : activeResources) {
            ResourceType type = typesById.get(resource.getResourceTypeId());
            if (type == null) {
                continue;
            }
            PriceRange range = computePriceRangeForResource(resource, currentRules);
            if (range.min() != null) {
                venueMinPrice = venueMinPrice == null ? range.min() : Math.min(venueMinPrice, range.min());
                venueMaxPrice = venueMaxPrice == null ? range.max() : Math.max(venueMaxPrice, range.max());
            }

            resourceResponses.add(new PublicResourceResponse(
                    resource.getId(),
                    type.getId(),
                    type.getCode(),
                    type.getName(),
                    type.getCategory(),
                    type.getSlotMinutes(),
                    resource.getName(),
                    resource.getDescription(),
                    resource.getCapacity(),
                    resource.getAttributes(),
                    resource.getSortOrder(),
                    range.min(),
                    range.max(),
                    imagesByResourceId.getOrDefault(resource.getId(), List.of())
            ));
        }

        return new PublicVenueDetailResponse(
                venue.getId(),
                venue.getSlug(),
                venue.getName(),
                venue.getDescription(),
                venue.getAddress(),
                venue.getWard(),
                venue.getDistrict(),
                venue.getCity(),
                venue.getLatitude(),
                venue.getLongitude(),
                venue.getPhone(),
                venue.getContactEmail(),
                venue.getTimezone(),
                openingHours,
                resourceTypeSummaries,
                resourceResponses,
                allVenueImages,
                venueMinPrice,
                venueMaxPrice
        );
    }

    public VenueAvailabilityResponse getVenueAvailability(
            String slug,
            LocalDate date,
            UUID resourceTypeId,
            UUID resourceId
    ) {
        if (date == null) {
            throw new AppException(ErrorCode.VALIDATION_ERROR, "Ngày cần xem lịch không được để trống");
        }

        Venue venue = resolveActivePublicVenue(slug);
        UUID venueId = venue.getId();
        UUID tenantId = venue.getTenantId();
        ZoneId venueZone = resolveZone(venue);
        short dayOfWeek = (short) date.getDayOfWeek().getValue();

        List<Resource> activeResources = resourceRepository.findAllInVenue(venueId, tenantId, resourceTypeId, true);
        if (resourceId != null) {
            activeResources = activeResources.stream()
                    .filter(r -> r.getId().equals(resourceId))
                    .toList();
            if (activeResources.isEmpty()) {
                throw new AppException(ErrorCode.RESOURCE_NOT_FOUND);
            }
        }

        VenueOpeningHours dayHours = openingHoursRepository
                .findAllByVenueIdAndTenantIdOrderByDayOfWeekAsc(venueId, tenantId)
                .stream()
                .filter(h -> h.getDayOfWeek() == dayOfWeek)
                .findFirst()
                .orElse(null);

        Map<UUID, ResourceType> typesById = loadResourceTypesById(activeResources);
        Map<UUID, BookingPolicy> policiesByTypeId = loadPoliciesByTypeId(venueId, tenantId);

        if (dayHours == null) {
            List<ResourceAvailabilityResponse> closedResources = activeResources.stream()
                    .map(resource -> toResourceAvailability(
                            resource,
                            typesById.get(resource.getResourceTypeId()),
                            policiesByTypeId.get(resource.getResourceTypeId()),
                            List.of()
                    ))
                    .filter(Objects::nonNull)
                    .toList();

            return new VenueAvailabilityResponse(
                    venueId,
                    venue.getSlug(),
                    venue.getName(),
                    venue.getTimezone(),
                    date,
                    dayOfWeek,
                    false,
                    null,
                    null,
                    closedResources
            );
        }

        Instant now = Instant.now(clock);
        Instant dayRangeStart = ZonedDateTime.of(date, dayHours.getOpenTime(), venueZone).toInstant();
        Instant dayRangeEnd = ZonedDateTime.of(date, dayHours.getCloseTime(), venueZone).toInstant();

        Map<UUID, List<Booking>> bookingsByResourceId = bookingRepository
                .findOccupyingBookingsForVenue(
                        venueId,
                        tenantId,
                        dayRangeStart,
                        dayRangeEnd,
                        AvailabilitySlotBuilder.CONFIRMED_BLOCKING_STATUSES,
                        now
                )
                .stream()
                .collect(Collectors.groupingBy(Booking::getResourceId));

        List<PricingRule> activeRules = pricingRuleRepository.findAllByVenueIdAndActiveTrue(venueId);
        List<VenueImageResponse> allVenueImages = venueImageService.listPublicImagesForVenue(venueId);
        Map<UUID, List<VenueImageResponse>> imagesByResourceId = new LinkedHashMap<>();
        for (VenueImageResponse img : allVenueImages) {
            if (img.resourceId() != null) {
                imagesByResourceId.computeIfAbsent(img.resourceId(), k -> new ArrayList<>()).add(img);
            }
        }

        List<ResourceAvailabilityResponse> resourceAvailabilities = new ArrayList<>(activeResources.size());
        for (Resource resource : activeResources) {
            ResourceType type = typesById.get(resource.getResourceTypeId());
            if (type == null) {
                continue;
            }
            BookingPolicy policy = policiesByTypeId.get(resource.getResourceTypeId());
            List<Booking> resourceBookings = bookingsByResourceId.getOrDefault(resource.getId(), List.of());

            List<AvailabilitySlotResponse> slots = availabilitySlotBuilder.buildSlots(
                    resource,
                    type.getSlotMinutes(),
                    date,
                    dayHours.getOpenTime(),
                    dayHours.getCloseTime(),
                    venueZone,
                    now,
                    resourceBookings,
                    activeRules,
                    policy
            );

            resourceAvailabilities.add(toResourceAvailability(resource, type, policy, slots));
        }

        return new VenueAvailabilityResponse(
                venueId,
                venue.getSlug(),
                venue.getName(),
                venue.getTimezone(),
                date,
                dayOfWeek,
                true,
                dayHours.getOpenTime(),
                dayHours.getCloseTime(),
                resourceAvailabilities
        );
    }

    public PriceCalculationResult quotePrice(String slug, PublicPriceQuoteRequest request) {
        Venue venue = resolveActivePublicVenue(slug);
        Resource resource = resourceRepository
                .findByIdAndVenueIdAndTenantId(request.resourceId(), venue.getId(), venue.getTenantId())
                .filter(Resource::isActive)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND));

        BookingPolicy policy = bookingPolicyRepository
                .findByVenueIdAndResourceTypeIdAndTenantId(venue.getId(), resource.getResourceTypeId(), venue.getTenantId())
                .orElse(null);

        List<PricingRule> activeRules = pricingRuleRepository.findAllByVenueIdAndActiveTrue(venue.getId());

        return pricingCalculatorService.calculate(
                resource,
                request.date(),
                request.startTime(),
                request.endTime(),
                activeRules,
                policy
        );
    }

    private Venue resolveActivePublicVenue(String slug) {
        if (slug == null || slug.isBlank()) {
            throw new AppException(ErrorCode.VENUE_NOT_FOUND);
        }
        Venue venue = venueRepository.findBySlugIgnoreCase(slug.trim())
                .orElseThrow(() -> new AppException(ErrorCode.VENUE_NOT_FOUND));
        if (venue.getStatus() != VenueStatus.ACTIVE) {
            throw new AppException(ErrorCode.VENUE_NOT_FOUND);
        }
        Tenant tenant = tenantRepository.findById(venue.getTenantId())
                .orElseThrow(() -> new AppException(ErrorCode.VENUE_NOT_FOUND));
        if (tenant.getStatus() != TenantStatus.ACTIVE) {
            throw new AppException(ErrorCode.VENUE_NOT_FOUND);
        }
        return venue;
    }

    private Map<UUID, ResourceType> loadResourceTypesById(List<Resource> resources) {
        Set<UUID> typeIds = resources.stream()
                .map(Resource::getResourceTypeId)
                .collect(Collectors.toSet());
        if (typeIds.isEmpty()) {
            return Map.of();
        }
        return resourceTypeRepository.findAllByIdIn(typeIds).stream()
                .collect(Collectors.toMap(ResourceType::getId, Function.identity()));
    }

    private Map<UUID, BookingPolicy> loadPoliciesByTypeId(UUID venueId, UUID tenantId) {
        return bookingPolicyRepository.findAllByVenueIdAndTenantIdOrderByCreatedAtAsc(venueId, tenantId)
                .stream()
                .collect(Collectors.toMap(BookingPolicy::getResourceTypeId, Function.identity(), (first, second) -> first));
    }

    private ResourceAvailabilityResponse toResourceAvailability(
            Resource resource,
            ResourceType type,
            BookingPolicy policy,
            List<AvailabilitySlotResponse> slots
    ) {
        if (type == null) {
            return null;
        }
        return new ResourceAvailabilityResponse(
                resource.getId(),
                type.getId(),
                type.getCode(),
                type.getName(),
                type.getCategory(),
                resource.getName(),
                resource.getDescription(),
                resource.getCapacity(),
                resource.getAttributes(),
                type.getSlotMinutes(),
                PublicBookingPolicySummary.fromOrDefault(policy),
                slots
        );
    }

    private PriceRange computePriceRangeForResource(Resource resource, List<PricingRule> rules) {
        Long min = null;
        Long max = null;
        for (PricingRule rule : rules) {
            if (!ruleAppliesToResource(rule, resource)) {
                continue;
            }
            long price = rule.getPricePerHour();
            min = min == null ? price : Math.min(min, price);
            max = max == null ? price : Math.max(max, price);
        }
        return new PriceRange(min, max);
    }

    private boolean ruleAppliesToResource(PricingRule rule, Resource resource) {
        if (rule.getResourceId() != null) {
            return rule.getResourceId().equals(resource.getId());
        }
        if (rule.getResourceTypeId() != null) {
            return rule.getResourceTypeId().equals(resource.getResourceTypeId());
        }
        return true;
    }

    private ZoneId resolveZone(Venue venue) {
        String tz = venue.getTimezone();
        if (tz == null || tz.isBlank()) {
            return ZoneId.of(Venue.DEFAULT_TIMEZONE);
        }
        try {
            return ZoneId.of(tz);
        } catch (DateTimeException ex) {
            return ZoneId.of(Venue.DEFAULT_TIMEZONE);
        }
    }

    private record PriceRange(Long min, Long max) {
    }
}
