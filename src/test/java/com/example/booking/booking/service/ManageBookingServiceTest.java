package com.example.booking.booking.service;

import com.example.booking.audit.service.AuditLogService;
import com.example.booking.auth.entity.enums.UserRole;
import com.example.booking.auth.repository.AppUserRepository;
import com.example.booking.booking.dto.CreateStaffBookingRequest;
import com.example.booking.booking.dto.ManageBookingItemResponse;
import com.example.booking.booking.dto.ManageCancelBookingRequest;
import com.example.booking.booking.dto.ManageVenueScheduleResponse;
import com.example.booking.booking.entity.Booking;
import com.example.booking.booking.entity.BookingEvent;
import com.example.booking.booking.entity.enums.BookingActorType;
import com.example.booking.booking.entity.enums.BookingSource;
import com.example.booking.booking.entity.enums.BookingStatus;
import com.example.booking.booking.entity.enums.CancelledBy;
import com.example.booking.booking.repository.BookingEventRepository;
import com.example.booking.booking.repository.BookingRepository;
import com.example.booking.common.exception.AppException;
import com.example.booking.common.exception.ErrorCode;
import com.example.booking.customerflag.service.CustomerFlagService;
import com.example.booking.notification.entity.EmailOutbox;
import com.example.booking.notification.repository.EmailOutboxRepository;
import com.example.booking.payment.repository.BookingPaymentSummaryRepository;
import com.example.booking.policy.repository.BookingPolicyRepository;
import com.example.booking.pricing.entity.PricingRule;
import com.example.booking.pricing.repository.PricingRuleRepository;
import com.example.booking.pricing.service.PricingCalculatorService;
import com.example.booking.resource.entity.Resource;
import com.example.booking.resource.entity.ResourceType;
import com.example.booking.resource.entity.enums.ResourceCategory;
import com.example.booking.resource.repository.ResourceRepository;
import com.example.booking.resource.repository.ResourceTypeRepository;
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

import java.time.*;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ManageBookingServiceTest {

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    @Mock
    private VenueRepository venueRepository;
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
    private BookingEventRepository bookingEventRepository;
    @Mock
    private EmailOutboxRepository emailOutboxRepository;
    @Mock
    private BookingPaymentSummaryRepository bookingPaymentSummaryRepository;
    @Mock
    private CustomerFlagService customerFlagService;
    @Mock
    private AppUserRepository appUserRepository;
    @Mock
    private AuditLogService auditLogService;

    private ManageBookingService service;
    private Instant fixedNow;

    private UUID tenantId;
    private UUID staffUserId;
    private UUID venueId;
    private UUID typeId;
    private UUID courtId;
    private Venue venue;
    private ResourceType badmintonType;
    private Resource court;
    private LocalDate targetDate;

    @BeforeEach
    void setUp() {
        targetDate = LocalDate.of(2026, 6, 18); // Thursday (4)
        fixedNow = ZonedDateTime.of(targetDate, LocalTime.of(10, 0), VN_ZONE).toInstant();
        service = new ManageBookingService(
                venueRepository,
                openingHoursRepository,
                resourceRepository,
                resourceTypeRepository,
                bookingPolicyRepository,
                pricingRuleRepository,
                bookingRepository,
                bookingEventRepository,
                emailOutboxRepository,
                bookingPaymentSummaryRepository,
                customerFlagService,
                appUserRepository,
                new PricingCalculatorService(),
                auditLogService,
                Clock.fixed(fixedNow, ZoneOffset.UTC)
        );
        lenient().when(customerFlagService.evaluateForTenant(any(), any(), any()))
                .thenReturn(CustomerFlagService.CustomerFlagEvaluation.none());
        lenient().when(customerFlagService.findAllForTenant(any())).thenReturn(List.of());

        tenantId = UUID.randomUUID();
        staffUserId = UUID.randomUUID();
        venueId = UUID.randomUUID();
        typeId = UUID.randomUUID();
        courtId = UUID.randomUUID();

        venue = Venue.builder()
                .id(venueId)
                .tenantId(tenantId)
                .slug("fitzone-ops")
                .name("FitZone Ops")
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

        court = Resource.builder()
                .id(courtId)
                .tenantId(tenantId)
                .venueId(venueId)
                .resourceTypeId(typeId)
                .name("Sân 01")
                .capacity(4)
                .active(true)
                .build();
    }

    @Test
    void getDailySchedule_returnsResourceRowsStatsAndExcludesCancelledByDefault() {
        when(venueRepository.findByIdAndTenantId(venueId, tenantId)).thenReturn(Optional.of(venue));
        when(openingHoursRepository.findAllByVenueIdAndTenantIdOrderByDayOfWeekAsc(venueId, tenantId))
                .thenReturn(List.of(
                        VenueOpeningHours.builder()
                                .tenantId(tenantId).venueId(venueId).dayOfWeek((short) 4)
                                .openTime(LocalTime.of(6, 0)).closeTime(LocalTime.of(22, 0)).build()
                ));
        when(resourceRepository.findAllInVenue(venueId, tenantId, null, false)).thenReturn(List.of(court));
        when(resourceTypeRepository.findAllByIdIn(any())).thenReturn(List.of(badmintonType));

        Booking confirmed = booking("DC-CONF01", BookingStatus.CONFIRMED, LocalTime.of(16, 0), LocalTime.of(17, 0), 80_000L);
        Booking checkedIn = booking("DC-CHKIN1", BookingStatus.CONFIRMED, LocalTime.of(17, 0), LocalTime.of(18, 0), 120_000L);
        checkedIn.setCheckedInAt(fixedNow);
        Booking cancelled = booking("DC-CANC01", BookingStatus.CANCELLED, LocalTime.of(18, 0), LocalTime.of(19, 0), 120_000L);

        when(bookingRepository.findDailyBookingsForVenue(eq(venueId), eq(tenantId), any(), any(), eq(fixedNow)))
                .thenReturn(List.of(confirmed, checkedIn, cancelled));

        ManageVenueScheduleResponse schedule = service.getDailySchedule(tenantId, venueId, targetDate, false);

        assertThat(schedule.open()).isTrue();
        assertThat(schedule.stats().totalActiveBookings()).isEqualTo(2);
        assertThat(schedule.stats().confirmedCount()).isEqualTo(2);
        assertThat(schedule.stats().checkedInCount()).isEqualTo(1);
        assertThat(schedule.stats().cancelledCount()).isEqualTo(1);
        assertThat(schedule.stats().expectedRevenue()).isEqualTo(200_000L);
        assertThat(schedule.resources()).hasSize(1);
        assertThat(schedule.resources().get(0).bookings()).extracting(ManageBookingItemResponse::code)
                .containsExactly("DC-CONF01", "DC-CHKIN1");
    }

    @Test
    void getDailySchedule_otherTenantVenue_throwsVenueNotFound() {
        UUID otherTenant = UUID.randomUUID();
        when(venueRepository.findByIdAndTenantId(venueId, otherTenant)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getDailySchedule(otherTenant, venueId, targetDate, false))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.VENUE_NOT_FOUND);
    }

    @Test
    void createStaffBooking_validRequest_createsConfirmedStaffBookingWithPriceAndEvent() {
        stubVenueCourtHoursForStaffBooking();
        when(pricingRuleRepository.findAllByVenueIdAndActiveTrue(venueId))
                .thenReturn(List.of(
                        PricingRule.builder()
                                .id(UUID.randomUUID()).tenantId(tenantId).venueId(venueId)
                                .resourceTypeId(typeId).name("Giờ vàng")
                                .daysOfWeek(PricingRule.ALL_DAYS)
                                .startTime(LocalTime.of(17, 0)).endTime(LocalTime.of(22, 0))
                                .pricePerHour(120_000L).active(true).build()
                ));
        when(bookingPolicyRepository.findByVenueIdAndResourceTypeIdAndTenantId(venueId, typeId, tenantId))
                .thenReturn(Optional.empty());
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

        CreateStaffBookingRequest req = new CreateStaffBookingRequest(
                courtId, targetDate, LocalTime.of(17, 0), LocalTime.of(19, 0),
                "Anh Tuấn Tại Quầy", "0903334444", null, (short) 4, "Đặt hộ", "Khách quen", null
        );

        ManageBookingItemResponse created = service.createStaffBooking(
                tenantId, staffUserId, UserRole.STAFF, venueId, req
        );

        assertThat(created.status()).isEqualTo(BookingStatus.CONFIRMED);
        assertThat(created.source()).isEqualTo(BookingSource.STAFF);
        assertThat(created.priceTotal()).isEqualTo(240_000L);
        assertThat(created.confirmedAt()).isEqualTo(fixedNow);
        assertThat(created.customerName()).isEqualTo("Anh Tuấn Tại Quầy");

        ArgumentCaptor<BookingEvent> eventCaptor = ArgumentCaptor.forClass(BookingEvent.class);
        verify(bookingEventRepository).save(eventCaptor.capture());
        assertThat(eventCaptor.getValue().getEventType()).isEqualTo("BOOKING_CREATED_BY_STAFF");
        assertThat(eventCaptor.getValue().getActorType()).isEqualTo(BookingActorType.STAFF);
        assertThat(eventCaptor.getValue().getActorUserId()).isEqualTo(staffUserId);
    }

    @Test
    void createStaffBooking_overlappingBooking_throwsSlotAlreadyTaken409() {
        stubVenueCourtHoursForStaffBooking();
        when(bookingRepository.findExpiredOverlappingHoldsForResource(any(), any(), any(), any()))
                .thenReturn(List.of());
        when(bookingRepository.existsOverlappingOccupyingBooking(any(), any(), any(), any(), any()))
                .thenReturn(true);

        CreateStaffBookingRequest req = new CreateStaffBookingRequest(
                courtId, targetDate, LocalTime.of(17, 0), LocalTime.of(18, 0),
                "Anh Tuấn", "0903334444", null, null, null, null, null
        );

        assertThatThrownBy(() -> service.createStaffBooking(tenantId, staffUserId, UserRole.OWNER, venueId, req))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.SLOT_ALREADY_TAKEN);
    }

    @Test
    void createStaffBooking_withOverridePriceAndNoPricingRule_usesOverridePrice() {
        stubVenueCourtHoursForStaffBooking();
        when(pricingRuleRepository.findAllByVenueIdAndActiveTrue(venueId)).thenReturn(List.of());
        when(bookingPolicyRepository.findByVenueIdAndResourceTypeIdAndTenantId(venueId, typeId, tenantId))
                .thenReturn(Optional.empty());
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

        CreateStaffBookingRequest req = new CreateStaffBookingRequest(
                courtId, targetDate, LocalTime.of(17, 0), LocalTime.of(18, 0),
                "Khách VIP", "0903334444", null, null, null, null, 150_000L
        );

        ManageBookingItemResponse created = service.createStaffBooking(
                tenantId, staffUserId, UserRole.OWNER, venueId, req
        );

        assertThat(created.priceTotal()).isEqualTo(150_000L);
        assertThat(created.status()).isEqualTo(BookingStatus.CONFIRMED);
    }

    @Test
    void checkInByCode_confirmedBooking_setsCheckedInAtAndWritesEvent() {
        Booking confirmed = booking("DC-SCAN01", BookingStatus.CONFIRMED, LocalTime.of(16, 0), LocalTime.of(17, 0), 80_000L);
        when(bookingRepository.findByCodeIgnoreCaseAndTenantIdForUpdate("DC-SCAN01", tenantId))
                .thenReturn(Optional.of(confirmed));
        when(bookingRepository.saveAndFlush(any(Booking.class))).thenAnswer(inv -> inv.getArgument(0));
        stubSingleBookingContext();

        ManageBookingItemResponse checkedIn = service.checkInByCode(tenantId, staffUserId, UserRole.OWNER, "dc-scan01");

        assertThat(checkedIn.checkedInAt()).isEqualTo(fixedNow);
        ArgumentCaptor<BookingEvent> eventCaptor = ArgumentCaptor.forClass(BookingEvent.class);
        verify(bookingEventRepository).save(eventCaptor.capture());
        assertThat(eventCaptor.getValue().getEventType()).isEqualTo("BOOKING_CHECKED_IN");
        assertThat(eventCaptor.getValue().getActorType()).isEqualTo(BookingActorType.OWNER);
    }

    @Test
    void checkInById_alreadyCheckedIn_throwsBookingAlreadyCheckedIn409() {
        Booking alreadyIn = booking("DC-IN01", BookingStatus.CONFIRMED, LocalTime.of(16, 0), LocalTime.of(17, 0), 80_000L);
        alreadyIn.setCheckedInAt(fixedNow.minusSeconds(60));
        when(bookingRepository.findByIdAndTenantIdForUpdate(alreadyIn.getId(), tenantId))
                .thenReturn(Optional.of(alreadyIn));

        assertThatThrownBy(() -> service.checkInById(tenantId, staffUserId, UserRole.STAFF, alreadyIn.getId()))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.BOOKING_ALREADY_CHECKED_IN);
    }

    @Test
    void checkInById_nonConfirmedBooking_throwsInvalidBookingStatus409() {
        Booking held = booking("DC-HELD01", BookingStatus.HELD, LocalTime.of(16, 0), LocalTime.of(17, 0), 80_000L);
        when(bookingRepository.findByIdAndTenantIdForUpdate(held.getId(), tenantId))
                .thenReturn(Optional.of(held));

        assertThatThrownBy(() -> service.checkInById(tenantId, staffUserId, UserRole.STAFF, held.getId()))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_BOOKING_STATUS);
    }

    @Test
    void completeBooking_confirmedBooking_marksCompletedSetsCheckedInIfMissingAndWritesEvent() {
        Booking confirmed = booking("DC-COMP01", BookingStatus.CONFIRMED, LocalTime.of(16, 0), LocalTime.of(17, 0), 80_000L);
        when(bookingRepository.findByIdAndTenantIdForUpdate(confirmed.getId(), tenantId))
                .thenReturn(Optional.of(confirmed));
        when(bookingRepository.saveAndFlush(any(Booking.class))).thenAnswer(inv -> inv.getArgument(0));
        stubSingleBookingContext();

        ManageBookingItemResponse completed = service.completeBooking(tenantId, staffUserId, UserRole.STAFF, confirmed.getId());

        assertThat(completed.status()).isEqualTo(BookingStatus.COMPLETED);
        assertThat(completed.checkedInAt()).isEqualTo(fixedNow);
        verify(bookingEventRepository).save(any(BookingEvent.class));
    }

    @Test
    void cancelBooking_confirmedBooking_marksCancelledByStaffWritesEventAndOutbox() {
        Booking confirmed = booking("DC-CANC99", BookingStatus.CONFIRMED, LocalTime.of(16, 0), LocalTime.of(17, 0), 80_000L);
        confirmed.setGuestEmail("khach@example.com");
        when(bookingRepository.findByIdAndTenantIdForUpdate(confirmed.getId(), tenantId))
                .thenReturn(Optional.of(confirmed));
        when(bookingRepository.saveAndFlush(any(Booking.class))).thenAnswer(inv -> inv.getArgument(0));
        stubSingleBookingContext();

        ManageBookingItemResponse cancelled = service.cancelBooking(
                tenantId, staffUserId, UserRole.STAFF, confirmed.getId(),
                new ManageCancelBookingRequest("Bảo trì đèn đột xuất")
        );

        assertThat(cancelled.status()).isEqualTo(BookingStatus.CANCELLED);
        assertThat(cancelled.cancelledBy()).isEqualTo(CancelledBy.STAFF);
        assertThat(cancelled.cancelReason()).isEqualTo("Bảo trì đèn đột xuất");
        verify(bookingEventRepository).save(any(BookingEvent.class));
        verify(emailOutboxRepository).save(any(EmailOutbox.class));
    }

    @Test
    void cancelBooking_completedBooking_throwsInvalidBookingStatus409() {
        Booking completed = booking("DC-DONE01", BookingStatus.COMPLETED, LocalTime.of(16, 0), LocalTime.of(17, 0), 80_000L);
        when(bookingRepository.findByIdAndTenantIdForUpdate(completed.getId(), tenantId))
                .thenReturn(Optional.of(completed));

        assertThatThrownBy(() -> service.cancelBooking(tenantId, staffUserId, UserRole.OWNER, completed.getId(), null))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_BOOKING_STATUS);
    }

    private void stubVenueCourtHoursForStaffBooking() {
        when(venueRepository.findByIdAndTenantId(venueId, tenantId)).thenReturn(Optional.of(venue));
        when(resourceRepository.findByIdForUpdate(courtId)).thenReturn(Optional.of(court));
        when(resourceTypeRepository.findById(typeId)).thenReturn(Optional.of(badmintonType));
        when(openingHoursRepository.findAllByVenueIdAndTenantIdOrderByDayOfWeekAsc(venueId, tenantId))
                .thenReturn(List.of(
                        VenueOpeningHours.builder()
                                .tenantId(tenantId).venueId(venueId).dayOfWeek((short) 4)
                                .openTime(LocalTime.of(6, 0)).closeTime(LocalTime.of(22, 0)).build()
                ));
    }

    private void stubSingleBookingContext() {
        when(venueRepository.findById(venueId)).thenReturn(Optional.of(venue));
        when(resourceRepository.findById(courtId)).thenReturn(Optional.of(court));
        when(resourceTypeRepository.findById(typeId)).thenReturn(Optional.of(badmintonType));
    }

    private Booking booking(String code, BookingStatus status, LocalTime start, LocalTime end, long price) {
        return Booking.builder()
                .id(UUID.randomUUID())
                .tenantId(tenantId)
                .venueId(venueId)
                .resourceId(courtId)
                .code(code)
                .status(status)
                .source(BookingSource.ONLINE)
                .startAt(ZonedDateTime.of(targetDate, start, VN_ZONE).toInstant())
                .endAt(ZonedDateTime.of(targetDate, end, VN_ZONE).toInstant())
                .guestName("Khách Test")
                .guestPhone("0901234567")
                .priceTotal(price)
                .depositRequired(0L)
                .confirmedAt(status == BookingStatus.CONFIRMED || status == BookingStatus.COMPLETED ? fixedNow : null)
                .createdAt(fixedNow)
                .build();
    }
}
