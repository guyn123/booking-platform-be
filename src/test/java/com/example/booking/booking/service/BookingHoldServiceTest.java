package com.example.booking.booking.service;

import com.example.booking.auth.repository.AppUserRepository;
import com.example.booking.booking.dto.BookingHoldResponse;
import com.example.booking.booking.dto.CreateBookingHoldRequest;
import com.example.booking.booking.entity.Booking;
import com.example.booking.booking.entity.BookingEvent;
import com.example.booking.booking.entity.enums.BookingActorType;
import com.example.booking.booking.entity.enums.BookingSource;
import com.example.booking.booking.entity.enums.BookingStatus;
import com.example.booking.booking.repository.BookingEventRepository;
import com.example.booking.booking.repository.BookingRepository;
import com.example.booking.common.exception.AppException;
import com.example.booking.common.exception.ErrorCode;
import com.example.booking.common.util.HashUtils;
import com.example.booking.customerflag.service.CustomerFlagService;
import com.example.booking.policy.entity.BookingPolicy;
import com.example.booking.policy.repository.BookingPolicyRepository;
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
import com.example.booking.venue.entity.Venue;
import com.example.booking.venue.entity.VenueOpeningHours;
import com.example.booking.venue.entity.enums.VenueStatus;
import com.example.booking.venue.repository.VenueOpeningHoursRepository;
import com.example.booking.venue.repository.VenueRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.*;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BookingHoldServiceTest {

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    @Mock
    private ResourceRepository resourceRepository;
    @Mock
    private ResourceTypeRepository resourceTypeRepository;
    @Mock
    private VenueRepository venueRepository;
    @Mock
    private TenantRepository tenantRepository;
    @Mock
    private VenueOpeningHoursRepository openingHoursRepository;
    @Mock
    private BookingPolicyRepository bookingPolicyRepository;
    @Mock
    private PricingRuleRepository pricingRuleRepository;
    @Mock
    private BookingRepository bookingRepository;
    @Mock
    private BookingEventRepository bookingEventRepository;
    @Mock
    private AppUserRepository appUserRepository;
    @Mock
    private CustomerFlagService customerFlagService;

    private BookingHoldService holdService;
    private Instant fixedNow;

    private UUID tenantId;
    private UUID venueId;
    private UUID typeId;
    private UUID resourceId;
    private Tenant activeTenant;
    private Venue activeVenue;
    private ResourceType badmintonType;
    private Resource activeCourt;
    private LocalDate targetDate;

    @BeforeEach
    void setUp() {
        targetDate = LocalDate.of(2026, 6, 18); // Thursday (dayOfWeek = 4)
        fixedNow = ZonedDateTime.of(targetDate, LocalTime.of(9, 0), VN_ZONE).toInstant();
        Clock fixedClock = Clock.fixed(fixedNow, ZoneOffset.UTC);

        holdService = new BookingHoldService(
                resourceRepository,
                resourceTypeRepository,
                venueRepository,
                tenantRepository,
                openingHoursRepository,
                bookingPolicyRepository,
                pricingRuleRepository,
                bookingRepository,
                bookingEventRepository,
                appUserRepository,
                customerFlagService,
                new PricingCalculatorService(),
                fixedClock
        );
        lenient().when(customerFlagService.evaluateForTenant(any(), any(), any()))
                .thenReturn(CustomerFlagService.CustomerFlagEvaluation.none());

        tenantId = UUID.randomUUID();
        venueId = UUID.randomUUID();
        typeId = UUID.randomUUID();
        resourceId = UUID.randomUUID();

        activeTenant = Tenant.builder().id(tenantId).name("FitZone").status(TenantStatus.ACTIVE).build();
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
        activeCourt = Resource.builder()
                .id(resourceId)
                .tenantId(tenantId)
                .venueId(venueId)
                .resourceTypeId(typeId)
                .name("Sân 01")
                .capacity(4)
                .active(true)
                .build();
    }

    @Test
    void createHold_validGuestRequest_savesHeldBookingWithSha256TokenExactPriceAndEvent() {
        stubActiveResourceVenueAndHours(LocalTime.of(6, 0), LocalTime.of(22, 0));
        BookingPolicy policy = BookingPolicy.builder()
                .holdMinutes((short) 15)
                .depositPercent((short) 30)
                .freeCancelHours(4)
                .minAdvanceMinutes(30)
                .maxAdvanceDays(30)
                .requireLogin(false)
                .build();
        when(bookingPolicyRepository.findByVenueIdAndResourceTypeIdAndTenantId(venueId, typeId, tenantId))
                .thenReturn(Optional.of(policy));
        stubStandardOffPeakAndPeakRules();
        when(bookingRepository.findExpiredOverlappingHoldsForResource(any(), any(), any(), any()))
                .thenReturn(List.of());
        when(bookingRepository.existsOverlappingOccupyingBooking(any(), any(), any(), any(), any()))
                .thenReturn(false);
        when(bookingRepository.existsByCode(any())).thenReturn(false);
        when(bookingRepository.saveAndFlush(any(Booking.class))).thenAnswer(inv -> {
            Booking b = inv.getArgument(0);
            if (b.getId() == null) b.setId(UUID.randomUUID());
            return b;
        });

        CreateBookingHoldRequest req = new CreateBookingHoldRequest(
                resourceId, targetDate, LocalTime.of(16, 0), LocalTime.of(18, 0),
                "Nguyễn Văn A", "0901234567", "guest@example.com", (short) 4, "Giao hữu", null
        );

        BookingHoldResponse response = holdService.createHold(req, null);

        assertThat(response.status()).isEqualTo(BookingStatus.HELD);
        assertThat(response.code()).startsWith("DC-");
        assertThat(response.priceTotal()).isEqualTo(200_000L);
        assertThat(response.depositRequired()).isEqualTo(60_000L);
        assertThat(response.depositPercent()).isEqualTo((short) 30);
        assertThat(response.holdMinutes()).isEqualTo((short) 15);
        assertThat(response.holdExpiresAt()).isEqualTo(fixedNow.plus(Duration.ofMinutes(15)));
        assertThat(response.holdToken()).isNotBlank();
        assertThat(response.priceBreakdown()).hasSize(2);

        ArgumentCaptor<Booking> bookingCaptor = ArgumentCaptor.forClass(Booking.class);
        verify(bookingRepository).saveAndFlush(bookingCaptor.capture());
        Booking persisted = bookingCaptor.getValue();
        assertThat(persisted.getSource()).isEqualTo(BookingSource.ONLINE);
        assertThat(persisted.getHoldTokenHash()).isEqualTo(HashUtils.sha256Hex(response.holdToken()));
        assertThat(persisted.getHoldTokenHash()).isNotEqualTo(response.holdToken());

        ArgumentCaptor<BookingEvent> eventCaptor = ArgumentCaptor.forClass(BookingEvent.class);
        verify(bookingEventRepository).save(eventCaptor.capture());
        BookingEvent event = eventCaptor.getValue();
        assertThat(event.getEventType()).isEqualTo("BOOKING_HELD");
        assertThat(event.getToStatus()).isEqualTo("HELD");
        assertThat(event.getActorType()).isEqualTo(BookingActorType.CUSTOMER);
    }

    @Test
    void createHold_policyRequiresLoginAndNoPrincipal_throwsUnauthorized() {
        stubActiveResourceVenueAndHours(LocalTime.of(6, 0), LocalTime.of(22, 0));
        when(bookingPolicyRepository.findByVenueIdAndResourceTypeIdAndTenantId(venueId, typeId, tenantId))
                .thenReturn(Optional.of(BookingPolicy.builder().requireLogin(true).build()));

        CreateBookingHoldRequest req = new CreateBookingHoldRequest(
                resourceId, targetDate, LocalTime.of(16, 0), LocalTime.of(17, 0),
                null, null, null, null, null, null
        );

        assertThatThrownBy(() -> holdService.createHold(req, null))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.UNAUTHORIZED);
    }

    @Test
    void createHold_durationBelowMinOrAboveMax_throwsBookingPolicyViolation() {
        stubActiveResourceVenueAndHours(LocalTime.of(6, 0), LocalTime.of(22, 0));
        when(bookingPolicyRepository.findByVenueIdAndResourceTypeIdAndTenantId(venueId, typeId, tenantId))
                .thenReturn(Optional.of(BookingPolicy.builder()
                        .minDurationMinutes((short) 120)
                        .maxDurationMinutes((short) 180)
                        .build()));

        CreateBookingHoldRequest tooShort = new CreateBookingHoldRequest(
                resourceId, targetDate, LocalTime.of(16, 0), LocalTime.of(17, 0),
                null, null, null, null, null, null
        );

        assertThatThrownBy(() -> holdService.createHold(tooShort, null))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.BOOKING_POLICY_VIOLATION);

        CreateBookingHoldRequest tooLong = new CreateBookingHoldRequest(
                resourceId, targetDate, LocalTime.of(16, 0), LocalTime.of(20, 0),
                null, null, null, null, null, null
        );

        assertThatThrownBy(() -> holdService.createHold(tooLong, null))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.BOOKING_POLICY_VIOLATION);
    }

    @Test
    void createHold_startBeforeMinAdvanceOrBeyondMaxAdvanceDays_throwsBookingPolicyViolation() {
        stubActiveResourceVenueAndHours(LocalTime.of(6, 0), LocalTime.of(22, 0));
        when(bookingPolicyRepository.findByVenueIdAndResourceTypeIdAndTenantId(venueId, typeId, tenantId))
                .thenReturn(Optional.of(BookingPolicy.builder()
                        .minAdvanceMinutes(90) // fixedNow is 09:00 -> earliest 10:30
                        .maxAdvanceDays(7)
                        .build()));

        CreateBookingHoldRequest tooSoon = new CreateBookingHoldRequest(
                resourceId, targetDate, LocalTime.of(10, 0), LocalTime.of(11, 0),
                null, null, null, null, null, null
        );
        assertThatThrownBy(() -> holdService.createHold(tooSoon, null))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.BOOKING_POLICY_VIOLATION);

        CreateBookingHoldRequest tooFar = new CreateBookingHoldRequest(
                resourceId, targetDate.plusDays(8), LocalTime.of(16, 0), LocalTime.of(17, 0),
                null, null, null, null, null, null
        );
        // Day of week for targetDate + 8 (Friday = 5)
        when(openingHoursRepository.findAllByVenueIdAndTenantIdOrderByDayOfWeekAsc(venueId, tenantId))
                .thenReturn(List.of(
                        VenueOpeningHours.builder().tenantId(tenantId).venueId(venueId).dayOfWeek((short) 4)
                                .openTime(LocalTime.of(6, 0)).closeTime(LocalTime.of(22, 0)).build(),
                        VenueOpeningHours.builder().tenantId(tenantId).venueId(venueId).dayOfWeek((short) 5)
                                .openTime(LocalTime.of(6, 0)).closeTime(LocalTime.of(22, 0)).build()
                ));

        assertThatThrownBy(() -> holdService.createHold(tooFar, null))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.BOOKING_POLICY_VIOLATION);
    }

    @Test
    void createHold_exceedsMaxHoursPerWeekForLoggedInCustomer_throwsBookingPolicyViolation() {
        stubActiveResourceVenueAndHours(LocalTime.of(6, 0), LocalTime.of(22, 0));
        UUID customerId = UUID.randomUUID();
        when(bookingPolicyRepository.findByVenueIdAndResourceTypeIdAndTenantId(venueId, typeId, tenantId))
                .thenReturn(Optional.of(BookingPolicy.builder()
                        .maxHoursPerWeek(new BigDecimal("3.0"))
                        .build()));

        Booking existing2h = Booking.builder()
                .startAt(ZonedDateTime.of(targetDate.minusDays(1), LocalTime.of(17, 0), VN_ZONE).toInstant())
                .endAt(ZonedDateTime.of(targetDate.minusDays(1), LocalTime.of(19, 0), VN_ZONE).toInstant())
                .status(BookingStatus.CONFIRMED)
                .build();
        when(bookingRepository.findActiveBookingsInWeekByCustomerUser(
                eq(venueId), eq(customerId), any(), any(), any(), eq(fixedNow)
        )).thenReturn(List.of(existing2h));

        // 2h existing + 2h new = 4h > 3h limit
        CreateBookingHoldRequest req = new CreateBookingHoldRequest(
                resourceId, targetDate, LocalTime.of(16, 0), LocalTime.of(18, 0),
                null, null, null, null, null, null
        );

        assertThatThrownBy(() -> holdService.createHold(req, customerId))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.BOOKING_POLICY_VIOLATION);
    }

    @Test
    void createHold_outsideOpeningHoursOrMisalignedSlot_throwsBadRequest() {
        stubActiveResourceVenueAndHours(LocalTime.of(6, 0), LocalTime.of(22, 0));

        CreateBookingHoldRequest outsideHours = new CreateBookingHoldRequest(
                resourceId, targetDate, LocalTime.of(21, 0), LocalTime.of(23, 0),
                null, null, null, null, null, null
        );
        assertThatThrownBy(() -> holdService.createHold(outsideHours, null))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.OUTSIDE_OPENING_HOURS);

        CreateBookingHoldRequest misaligned = new CreateBookingHoldRequest(
                resourceId, targetDate, LocalTime.of(16, 30), LocalTime.of(17, 30),
                null, null, null, null, null, null
        );
        assertThatThrownBy(() -> holdService.createHold(misaligned, null))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_BOOKING_TIME);
    }

    @Test
    void createHold_overlappingOccupyingBooking_throwsSlotAlreadyTaken409() {
        stubActiveResourceVenueAndHours(LocalTime.of(6, 0), LocalTime.of(22, 0));
        when(bookingPolicyRepository.findByVenueIdAndResourceTypeIdAndTenantId(venueId, typeId, tenantId))
                .thenReturn(Optional.empty());
        when(bookingRepository.findExpiredOverlappingHoldsForResource(any(), any(), any(), any()))
                .thenReturn(List.of());
        when(bookingRepository.existsOverlappingOccupyingBooking(any(), any(), any(), any(), any()))
                .thenReturn(true);

        CreateBookingHoldRequest req = new CreateBookingHoldRequest(
                resourceId, targetDate, LocalTime.of(17, 0), LocalTime.of(18, 0),
                null, null, null, null, null, null
        );

        assertThatThrownBy(() -> holdService.createHold(req, null))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.SLOT_ALREADY_TAKEN);
    }

    @Test
    void createHold_postgresGistExclusionConstraintViolation_mapsToSlotAlreadyTaken409() {
        stubActiveResourceVenueAndHours(LocalTime.of(6, 0), LocalTime.of(22, 0));
        when(bookingPolicyRepository.findByVenueIdAndResourceTypeIdAndTenantId(venueId, typeId, tenantId))
                .thenReturn(Optional.empty());
        stubStandardOffPeakAndPeakRules();
        when(bookingRepository.findExpiredOverlappingHoldsForResource(any(), any(), any(), any()))
                .thenReturn(List.of());
        when(bookingRepository.existsOverlappingOccupyingBooking(any(), any(), any(), any(), any()))
                .thenReturn(false);
        when(bookingRepository.existsByCode(any())).thenReturn(false);

        SQLException pgGist = new SQLException(
                "ERROR: conflicting key value violates exclusion constraint \"booking_no_overlap\"",
                "23P01"
        );
        when(bookingRepository.saveAndFlush(any(Booking.class)))
                .thenThrow(new DataIntegrityViolationException("constraint violation", pgGist));

        CreateBookingHoldRequest req = new CreateBookingHoldRequest(
                resourceId, targetDate, LocalTime.of(17, 0), LocalTime.of(18, 0),
                null, null, null, null, null, null
        );

        assertThatThrownBy(() -> holdService.createHold(req, null))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.SLOT_ALREADY_TAKEN);
    }

    @Test
    void createHold_staleExpiredHoldOnSameSlot_expiresStaleHoldInlineAndCreatesNewHold() {
        stubActiveResourceVenueAndHours(LocalTime.of(6, 0), LocalTime.of(22, 0));
        when(bookingPolicyRepository.findByVenueIdAndResourceTypeIdAndTenantId(venueId, typeId, tenantId))
                .thenReturn(Optional.empty());
        stubStandardOffPeakAndPeakRules();

        Booking staleHold = Booking.builder()
                .id(UUID.randomUUID())
                .tenantId(tenantId)
                .venueId(venueId)
                .resourceId(resourceId)
                .code("DC-STALE01")
                .status(BookingStatus.HELD)
                .holdExpiresAt(fixedNow.minusSeconds(30))
                .build();

        when(bookingRepository.findExpiredOverlappingHoldsForResource(any(), any(), any(), eq(fixedNow)))
                .thenReturn(List.of(staleHold));
        when(bookingRepository.existsOverlappingOccupyingBooking(any(), any(), any(), any(), any()))
                .thenReturn(false);
        when(bookingRepository.existsByCode(any())).thenReturn(false);
        when(bookingRepository.saveAndFlush(any(Booking.class))).thenAnswer(inv -> {
            Booking b = inv.getArgument(0);
            if (b.getId() == null) b.setId(UUID.randomUUID());
            return b;
        });

        CreateBookingHoldRequest req = new CreateBookingHoldRequest(
                resourceId, targetDate, LocalTime.of(17, 0), LocalTime.of(18, 0),
                null, null, null, null, null, null
        );

        BookingHoldResponse response = holdService.createHold(req, null);

        assertThat(staleHold.getStatus()).isEqualTo(BookingStatus.EXPIRED);
        assertThat(response.status()).isEqualTo(BookingStatus.HELD);
        verify(bookingEventRepository, times(2)).save(any(BookingEvent.class));
    }

    private void stubActiveResourceVenueAndHours(LocalTime open, LocalTime close) {
        when(resourceRepository.findByIdForUpdate(resourceId)).thenReturn(Optional.of(activeCourt));
        when(venueRepository.findById(venueId)).thenReturn(Optional.of(activeVenue));
        when(tenantRepository.findById(tenantId)).thenReturn(Optional.of(activeTenant));
        when(resourceTypeRepository.findById(typeId)).thenReturn(Optional.of(badmintonType));
        when(openingHoursRepository.findAllByVenueIdAndTenantIdOrderByDayOfWeekAsc(venueId, tenantId))
                .thenReturn(List.of(
                        VenueOpeningHours.builder()
                                .tenantId(tenantId)
                                .venueId(venueId)
                                .dayOfWeek((short) targetDate.getDayOfWeek().getValue())
                                .openTime(open)
                                .closeTime(close)
                                .build()
                ));
    }

    private void stubStandardOffPeakAndPeakRules() {
        when(pricingRuleRepository.findAllByVenueIdAndActiveTrue(venueId))
                .thenReturn(List.of(
                        PricingRule.builder()
                                .id(UUID.randomUUID()).tenantId(tenantId).venueId(venueId)
                                .resourceTypeId(typeId).name("Giờ thường")
                                .daysOfWeek(PricingRule.ALL_DAYS)
                                .startTime(LocalTime.of(6, 0)).endTime(LocalTime.of(17, 0))
                                .pricePerHour(80_000L).priority(0).active(true).build(),
                        PricingRule.builder()
                                .id(UUID.randomUUID()).tenantId(tenantId).venueId(venueId)
                                .resourceTypeId(typeId).name("Giờ vàng")
                                .daysOfWeek(PricingRule.ALL_DAYS)
                                .startTime(LocalTime.of(17, 0)).endTime(LocalTime.of(22, 0))
                                .pricePerHour(120_000L).priority(10).active(true).build()
                ));
    }
}
