package com.example.booking.venue.service;

import com.example.booking.booking.repository.BookingRepository;
import com.example.booking.common.exception.AppException;
import com.example.booking.common.exception.ErrorCode;
import com.example.booking.media.service.VenueImageService;
import com.example.booking.policy.entity.BookingPolicy;
import com.example.booking.policy.repository.BookingPolicyRepository;
import com.example.booking.pricing.dto.PriceCalculationResult;
import com.example.booking.pricing.entity.PricingRule;
import com.example.booking.pricing.repository.PricingRuleRepository;
import com.example.booking.pricing.service.PricingCalculatorService;
import com.example.booking.resource.entity.Resource;
import com.example.booking.resource.entity.ResourceType;
import com.example.booking.resource.entity.enums.ResourceCategory;
import com.example.booking.resource.repository.ResourceRepository;
import com.example.booking.resource.repository.ResourceTypeRepository;
import com.example.booking.tenant.entity.Tenant;
import com.example.booking.tenant.entity.enums.TenantStatus;
import com.example.booking.tenant.repository.TenantRepository;
import com.example.booking.venue.dto.PublicPriceQuoteRequest;
import com.example.booking.venue.dto.PublicVenueDetailResponse;
import com.example.booking.venue.dto.VenueAvailabilityResponse;
import com.example.booking.venue.entity.Venue;
import com.example.booking.venue.entity.VenueOpeningHours;
import com.example.booking.venue.entity.enums.VenueStatus;
import com.example.booking.venue.repository.VenueOpeningHoursRepository;
import com.example.booking.venue.repository.VenueRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.*;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PublicVenueServiceTest {

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    @Mock
    private VenueRepository venueRepository;
    @Mock
    private TenantRepository tenantRepository;
    @Mock
    private VenueOpeningHoursRepository openingHoursRepository;
    @Mock
    private ResourceRepository resourceRepository;
    @Mock
    private ResourceTypeRepository resourceTypeRepository;
    @Mock
    private BookingPolicyRepository bookingPolicyRepository;
    @Mock
    private PricingRuleRepository pricingRuleRepository;
    @Mock
    private BookingRepository bookingRepository;
    @Mock
    private VenueImageService venueImageService;

    private PublicVenueService publicVenueService;
    private Clock fixedClock;

    private UUID tenantId;
    private UUID venueId;
    private UUID typeId;
    private Venue activeVenue;
    private Tenant activeTenant;
    private ResourceType badmintonType;
    private Resource court1;

    @BeforeEach
    void setUp() {
        fixedClock = Clock.fixed(
                ZonedDateTime.of(2026, 6, 18, 8, 0, 0, 0, VN_ZONE).toInstant(),
                ZoneOffset.UTC
        );
        PricingCalculatorService pricingCalculator = new PricingCalculatorService();
        AvailabilitySlotBuilder slotBuilder = new AvailabilitySlotBuilder(pricingCalculator);

        publicVenueService = new PublicVenueService(
                venueRepository,
                tenantRepository,
                openingHoursRepository,
                resourceRepository,
                resourceTypeRepository,
                bookingPolicyRepository,
                pricingRuleRepository,
                bookingRepository,
                venueImageService,
                pricingCalculator,
                slotBuilder,
                fixedClock
        );

        tenantId = UUID.randomUUID();
        venueId = UUID.randomUUID();
        typeId = UUID.randomUUID();

        activeTenant = Tenant.builder()
                .id(tenantId)
                .name("FitZone")
                .status(TenantStatus.ACTIVE)
                .build();

        activeVenue = Venue.builder()
                .id(venueId)
                .tenantId(tenantId)
                .slug("fitzone-nguyen-trai")
                .name("Sân cầu lông FitZone")
                .address("123 Nguyễn Trãi")
                .city("Hà Nội")
                .timezone(Venue.DEFAULT_TIMEZONE)
                .status(VenueStatus.ACTIVE)
                .build();

        badmintonType = ResourceType.builder()
                .id(typeId)
                .code("BADMINTON")
                .name("Cầu lông")
                .category(ResourceCategory.THE_THAO)
                .slotMinutes((short) 60)
                .active(true)
                .build();

        court1 = Resource.builder()
                .id(UUID.randomUUID())
                .tenantId(tenantId)
                .venueId(venueId)
                .resourceTypeId(typeId)
                .name("Sân 01")
                .capacity(4)
                .active(true)
                .sortOrder(1)
                .build();
    }

    @Test
    void getPublicVenueBySlug_hiddenVenue_throwsVenueNotFound() {
        Venue hidden = Venue.builder()
                .id(venueId)
                .tenantId(tenantId)
                .slug("hidden-venue")
                .status(VenueStatus.HIDDEN)
                .build();
        when(venueRepository.findBySlugIgnoreCase("hidden-venue")).thenReturn(Optional.of(hidden));

        assertThatThrownBy(() -> publicVenueService.getPublicVenueBySlug("hidden-venue"))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.VENUE_NOT_FOUND);
    }

    @Test
    void getPublicVenueBySlug_suspendedTenant_throwsVenueNotFound() {
        Tenant suspended = Tenant.builder().id(tenantId).status(TenantStatus.SUSPENDED).build();
        when(venueRepository.findBySlugIgnoreCase("fitzone-nguyen-trai")).thenReturn(Optional.of(activeVenue));
        when(tenantRepository.findById(tenantId)).thenReturn(Optional.of(suspended));

        assertThatThrownBy(() -> publicVenueService.getPublicVenueBySlug("fitzone-nguyen-trai"))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.VENUE_NOT_FOUND);
    }

    @Test
    void getPublicVenueBySlug_activeVenue_returnsResourcesPoliciesAndPriceRange() {
        when(venueRepository.findBySlugIgnoreCase("fitzone-nguyen-trai")).thenReturn(Optional.of(activeVenue));
        when(tenantRepository.findById(tenantId)).thenReturn(Optional.of(activeTenant));
        when(openingHoursRepository.findAllByVenueIdAndTenantIdOrderByDayOfWeekAsc(venueId, tenantId))
                .thenReturn(List.of(
                        VenueOpeningHours.builder()
                                .tenantId(tenantId).venueId(venueId).dayOfWeek((short) 4)
                                .openTime(LocalTime.of(6, 0)).closeTime(LocalTime.of(22, 0)).build()
                ));
        when(resourceRepository.findAllInVenue(venueId, tenantId, null, true)).thenReturn(List.of(court1));
        when(resourceTypeRepository.findAllByIdIn(any())).thenReturn(List.of(badmintonType));
        when(bookingPolicyRepository.findAllByVenueIdAndTenantIdOrderByCreatedAtAsc(venueId, tenantId))
                .thenReturn(List.of(
                        BookingPolicy.builder()
                                .tenantId(tenantId).venueId(venueId).resourceTypeId(typeId)
                                .holdMinutes((short) 15).depositPercent((short) 30).build()
                ));
        when(pricingRuleRepository.findAllByVenueIdAndActiveTrue(venueId))
                .thenReturn(List.of(
                        PricingRule.builder()
                                .id(UUID.randomUUID()).tenantId(tenantId).venueId(venueId)
                                .resourceTypeId(typeId).name("Giờ thường")
                                .daysOfWeek(PricingRule.ALL_DAYS)
                                .startTime(LocalTime.of(6, 0)).endTime(LocalTime.of(17, 0))
                                .pricePerHour(80_000L).active(true).build(),
                        PricingRule.builder()
                                .id(UUID.randomUUID()).tenantId(tenantId).venueId(venueId)
                                .resourceTypeId(typeId).name("Giờ vàng")
                                .daysOfWeek(PricingRule.ALL_DAYS)
                                .startTime(LocalTime.of(17, 0)).endTime(LocalTime.of(22, 0))
                                .pricePerHour(120_000L).active(true).build()
                ));

        when(venueImageService.listPublicImagesForVenue(venueId)).thenReturn(List.of());
        PublicVenueDetailResponse detail = publicVenueService.getPublicVenueBySlug("fitzone-nguyen-trai");

        assertThat(detail.slug()).isEqualTo("fitzone-nguyen-trai");
        assertThat(detail.openingHours()).hasSize(1);
        assertThat(detail.resourceTypes()).hasSize(1);
        assertThat(detail.resourceTypes().get(0).policy().depositPercent()).isEqualTo((short) 30);
        assertThat(detail.resources()).hasSize(1);
        assertThat(detail.minPricePerHour()).isEqualTo(80_000L);
        assertThat(detail.maxPricePerHour()).isEqualTo(120_000L);
    }

    @Test
    void getVenueAvailability_closedDayOfWeek_returnsOpenFalseAndEmptySlots() {
        LocalDate sunday = LocalDate.of(2026, 6, 21); // dayOfWeek = 7 (not in openingHours)
        when(venueRepository.findBySlugIgnoreCase("fitzone-nguyen-trai")).thenReturn(Optional.of(activeVenue));
        when(tenantRepository.findById(tenantId)).thenReturn(Optional.of(activeTenant));
        when(openingHoursRepository.findAllByVenueIdAndTenantIdOrderByDayOfWeekAsc(venueId, tenantId))
                .thenReturn(List.of(
                        VenueOpeningHours.builder()
                                .tenantId(tenantId).venueId(venueId).dayOfWeek((short) 1)
                                .openTime(LocalTime.of(6, 0)).closeTime(LocalTime.of(22, 0)).build()
                ));
        when(resourceRepository.findAllInVenue(venueId, tenantId, null, true)).thenReturn(List.of(court1));
        when(resourceTypeRepository.findAllByIdIn(any())).thenReturn(List.of(badmintonType));
        when(bookingPolicyRepository.findAllByVenueIdAndTenantIdOrderByCreatedAtAsc(venueId, tenantId))
                .thenReturn(List.of());

        VenueAvailabilityResponse availability = publicVenueService.getVenueAvailability(
                "fitzone-nguyen-trai", sunday, null, null
        );

        assertThat(availability.open()).isFalse();
        assertThat(availability.openTime()).isNull();
        assertThat(availability.closeTime()).isNull();
        assertThat(availability.resources()).hasSize(1);
        assertThat(availability.resources().get(0).slots()).isEmpty();
    }

    @Test
    void getVenueAvailability_unknownResourceFilter_throwsResourceNotFound() {
        LocalDate date = LocalDate.of(2026, 6, 18);
        UUID missingResourceId = UUID.randomUUID();
        when(venueRepository.findBySlugIgnoreCase("fitzone-nguyen-trai")).thenReturn(Optional.of(activeVenue));
        when(tenantRepository.findById(tenantId)).thenReturn(Optional.of(activeTenant));
        when(resourceRepository.findAllInVenue(venueId, tenantId, null, true)).thenReturn(List.of(court1));

        assertThatThrownBy(() -> publicVenueService.getVenueAvailability(
                "fitzone-nguyen-trai", date, null, missingResourceId
        ))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
    }

    @Test
    void quotePrice_activeVenueAndActiveResource_returnsExactBreakdown() {
        when(venueRepository.findBySlugIgnoreCase("fitzone-nguyen-trai")).thenReturn(Optional.of(activeVenue));
        when(tenantRepository.findById(tenantId)).thenReturn(Optional.of(activeTenant));
        when(resourceRepository.findByIdAndVenueIdAndTenantId(court1.getId(), venueId, tenantId))
                .thenReturn(Optional.of(court1));
        when(bookingPolicyRepository.findByVenueIdAndResourceTypeIdAndTenantId(venueId, typeId, tenantId))
                .thenReturn(Optional.of(BookingPolicy.builder().depositPercent((short) 25).build()));
        when(pricingRuleRepository.findAllByVenueIdAndActiveTrue(venueId))
                .thenReturn(List.of(
                        PricingRule.builder()
                                .id(UUID.randomUUID()).tenantId(tenantId).venueId(venueId)
                                .resourceTypeId(typeId).name("Giờ vàng")
                                .daysOfWeek(PricingRule.ALL_DAYS)
                                .startTime(LocalTime.of(17, 0)).endTime(LocalTime.of(22, 0))
                                .pricePerHour(120_000L).active(true).build()
                ));

        PriceCalculationResult quote = publicVenueService.quotePrice(
                "fitzone-nguyen-trai",
                new PublicPriceQuoteRequest(court1.getId(), LocalDate.of(2026, 6, 18), LocalTime.of(17, 0), LocalTime.of(19, 0))
        );

        assertThat(quote.priceTotal()).isEqualTo(240_000L);
        assertThat(quote.depositRequired()).isEqualTo(60_000L);
        assertThat(quote.priceBreakdown()).hasSize(1);
    }
}
