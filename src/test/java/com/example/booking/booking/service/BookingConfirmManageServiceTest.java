package com.example.booking.booking.service;

import com.example.booking.auth.entity.AppUser;
import com.example.booking.auth.entity.enums.UserRole;
import com.example.booking.auth.repository.AppUserRepository;
import com.example.booking.booking.dto.BookingConfirmResponse;
import com.example.booking.booking.dto.CancelPublicBookingRequest;
import com.example.booking.booking.dto.ConfirmBookingRequest;
import com.example.booking.booking.dto.PublicBookingDetailResponse;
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
import com.example.booking.common.util.HashUtils;
import com.example.booking.customerflag.service.CustomerFlagService;
import com.example.booking.notification.entity.EmailOutbox;
import com.example.booking.notification.repository.EmailOutboxRepository;
import com.example.booking.payment.dto.BookingPaymentSummary;
import com.example.booking.payment.repository.BookingPaymentSummaryRepository;
import com.example.booking.policy.entity.BookingPolicy;
import com.example.booking.policy.repository.BookingPolicyRepository;
import com.example.booking.resource.entity.Resource;
import com.example.booking.resource.entity.ResourceType;
import com.example.booking.resource.entity.enums.ResourceCategory;
import com.example.booking.resource.repository.ResourceRepository;
import com.example.booking.resource.repository.ResourceTypeRepository;
import com.example.booking.venue.entity.Venue;
import com.example.booking.venue.entity.enums.VenueStatus;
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
class BookingConfirmManageServiceTest {

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    @Mock
    private BookingRepository bookingRepository;
    @Mock
    private BookingEventRepository bookingEventRepository;
    @Mock
    private VenueRepository venueRepository;
    @Mock
    private ResourceRepository resourceRepository;
    @Mock
    private ResourceTypeRepository resourceTypeRepository;
    @Mock
    private BookingPolicyRepository bookingPolicyRepository;
    @Mock
    private AppUserRepository appUserRepository;
    @Mock
    private EmailOutboxRepository emailOutboxRepository;
    @Mock
    private BookingPaymentSummaryRepository bookingPaymentSummaryRepository;
    @Mock
    private CustomerFlagService customerFlagService;

    private BookingConfirmManageService service;
    private Instant fixedNow;

    private UUID tenantId;
    private UUID venueId;
    private UUID typeId;
    private UUID resourceId;
    private UUID bookingId;
    private Venue venue;
    private Resource resource;
    private ResourceType badmintonType;
    private String rawHoldToken;
    private Booking heldBooking;

    @BeforeEach
    void setUp() {
        LocalDate date = LocalDate.of(2026, 6, 18);
        fixedNow = ZonedDateTime.of(date, LocalTime.of(10, 0), VN_ZONE).toInstant();
        service = new BookingConfirmManageService(
                bookingRepository,
                bookingEventRepository,
                venueRepository,
                resourceRepository,
                resourceTypeRepository,
                bookingPolicyRepository,
                appUserRepository,
                emailOutboxRepository,
                bookingPaymentSummaryRepository,
                customerFlagService,
                Clock.fixed(fixedNow, ZoneOffset.UTC)
        );
        lenient().when(customerFlagService.evaluateForTenant(any(), any(), any()))
                .thenReturn(CustomerFlagService.CustomerFlagEvaluation.none());

        tenantId = UUID.randomUUID();
        venueId = UUID.randomUUID();
        typeId = UUID.randomUUID();
        resourceId = UUID.randomUUID();
        bookingId = UUID.randomUUID();

        venue = Venue.builder()
                .id(venueId)
                .tenantId(tenantId)
                .slug("fitzone-nguyen-trai")
                .name("Sân cầu lông FitZone")
                .address("123 Nguyễn Trãi")
                .district("Thanh Xuân")
                .city("Hà Nội")
                .phone("0901234567")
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

        resource = Resource.builder()
                .id(resourceId)
                .tenantId(tenantId)
                .venueId(venueId)
                .resourceTypeId(typeId)
                .name("Sân 01")
                .capacity(4)
                .active(true)
                .build();

        rawHoldToken = "secret-hold-token-123";
        heldBooking = Booking.builder()
                .id(bookingId)
                .tenantId(tenantId)
                .venueId(venueId)
                .resourceId(resourceId)
                .code("DC-ABCD1234")
                .status(BookingStatus.HELD)
                .source(BookingSource.ONLINE)
                .startAt(ZonedDateTime.of(date, LocalTime.of(16, 0), VN_ZONE).toInstant())
                .endAt(ZonedDateTime.of(date, LocalTime.of(18, 0), VN_ZONE).toInstant())
                .priceTotal(200_000L)
                .depositRequired(0L)
                .holdExpiresAt(fixedNow.plus(Duration.ofMinutes(10)))
                .holdTokenHash(HashUtils.sha256Hex(rawHoldToken))
                .createdAt(fixedNow.minusSeconds(30))
                .build();
    }

    @Test
    void confirmBooking_validGuestHoldTokenAndContact_confirmsGeneratesManageTokenWritesEventAndOutbox() {
        stubVenueResourceAndPolicy(4);
        when(bookingRepository.findByIdForUpdate(bookingId)).thenReturn(Optional.of(heldBooking));
        when(bookingRepository.saveAndFlush(any(Booking.class))).thenAnswer(inv -> inv.getArgument(0));

        ConfirmBookingRequest req = new ConfirmBookingRequest(
                rawHoldToken, "Nguyễn Minh", "0909888777", "minh@example.com", (short) 4, "Đánh đôi", "Cần mượn vợt"
        );

        BookingConfirmResponse response = service.confirmBooking(bookingId, req, null);

        assertThat(response.manageToken()).isNotBlank();
        assertThat(response.booking().status()).isEqualTo(BookingStatus.CONFIRMED);
        assertThat(response.booking().confirmedAt()).isEqualTo(fixedNow);
        assertThat(response.booking().guestName()).isEqualTo("Nguyễn Minh");
        assertThat(response.booking().guestPhone()).isEqualTo("0909888777");
        assertThat(response.booking().guestEmail()).isEqualTo("minh@example.com");
        assertThat(response.booking().freeCancelHours()).isEqualTo(4);
        assertThat(response.booking().canCancel()).isTrue();
        assertThat(response.booking().freeCancelEligible()).isTrue();

        assertThat(heldBooking.getManageTokenHash()).isEqualTo(HashUtils.sha256Hex(response.manageToken()));
        assertThat(heldBooking.getHoldTokenHash()).isNull();
        assertThat(heldBooking.getHoldExpiresAt()).isNull();

        ArgumentCaptor<BookingEvent> eventCaptor = ArgumentCaptor.forClass(BookingEvent.class);
        verify(bookingEventRepository).save(eventCaptor.capture());
        assertThat(eventCaptor.getValue().getEventType()).isEqualTo("BOOKING_CONFIRMED");
        assertThat(eventCaptor.getValue().getFromStatus()).isEqualTo("HELD");
        assertThat(eventCaptor.getValue().getToStatus()).isEqualTo("CONFIRMED");

        ArgumentCaptor<EmailOutbox> outboxCaptor = ArgumentCaptor.forClass(EmailOutbox.class);
        verify(emailOutboxRepository).save(outboxCaptor.capture());
        assertThat(outboxCaptor.getValue().getToEmail()).isEqualTo("minh@example.com");
        assertThat(outboxCaptor.getValue().getTemplate()).isEqualTo("BOOKING_CONFIRMED");
    }

    @Test
    void confirmBooking_wrongHoldToken_throwsInvalidHoldToken403() {
        when(bookingRepository.findByIdForUpdate(bookingId)).thenReturn(Optional.of(heldBooking));

        ConfirmBookingRequest req = new ConfirmBookingRequest(
                "wrong-token", "Nguyễn Minh", "0909888777", null, null, null, null
        );

        assertThatThrownBy(() -> service.confirmBooking(bookingId, req, null))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_HOLD_TOKEN);
    }

    @Test
    void confirmBooking_expiredHold_marksExpiredWritesSystemEventAndThrowsHoldExpired409() {
        heldBooking.setHoldExpiresAt(fixedNow.minusSeconds(5));
        when(bookingRepository.findByIdForUpdate(bookingId)).thenReturn(Optional.of(heldBooking));
        when(bookingRepository.saveAndFlush(any(Booking.class))).thenAnswer(inv -> inv.getArgument(0));

        ConfirmBookingRequest req = new ConfirmBookingRequest(
                rawHoldToken, "Nguyễn Minh", "0909888777", null, null, null, null
        );

        assertThatThrownBy(() -> service.confirmBooking(bookingId, req, null))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.HOLD_EXPIRED);

        assertThat(heldBooking.getStatus()).isEqualTo(BookingStatus.EXPIRED);
        ArgumentCaptor<BookingEvent> eventCaptor = ArgumentCaptor.forClass(BookingEvent.class);
        verify(bookingEventRepository).save(eventCaptor.capture());
        assertThat(eventCaptor.getValue().getEventType()).isEqualTo("BOOKING_EXPIRED");
        assertThat(eventCaptor.getValue().getActorType()).isEqualTo(BookingActorType.SYSTEM);
    }

    @Test
    void confirmBooking_guestMissingNameOrContactInfo_throwsValidationError400() {
        stubVenueResourceAndPolicy(2);
        when(bookingRepository.findByIdForUpdate(bookingId)).thenReturn(Optional.of(heldBooking));

        ConfirmBookingRequest missingName = new ConfirmBookingRequest(
                rawHoldToken, "   ", "0909888777", null, null, null, null
        );
        assertThatThrownBy(() -> service.confirmBooking(bookingId, missingName, null))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.VALIDATION_ERROR);

        ConfirmBookingRequest missingPhoneAndEmail = new ConfirmBookingRequest(
                rawHoldToken, "Nguyễn Minh", "  ", null, null, null, null
        );
        assertThatThrownBy(() -> service.confirmBooking(bookingId, missingPhoneAndEmail, null))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.VALIDATION_ERROR);
    }

    @Test
    void confirmBooking_loggedInCustomerWithoutGuestFields_fillsContactFromAppUserProfile() {
        UUID customerId = UUID.randomUUID();
        heldBooking.setCustomerUserId(customerId);
        AppUser customer = AppUser.builder()
                .id(customerId)
                .fullName("Trần Thị Lan")
                .email("lan@datcho.vn")
                .phone("0912345678")
                .role(UserRole.CUSTOMER)
                .build();

        stubVenueResourceAndPolicy(2);
        when(bookingRepository.findByIdForUpdate(bookingId)).thenReturn(Optional.of(heldBooking));
        when(appUserRepository.findById(customerId)).thenReturn(Optional.of(customer));
        when(bookingRepository.saveAndFlush(any(Booking.class))).thenAnswer(inv -> inv.getArgument(0));

        ConfirmBookingRequest req = new ConfirmBookingRequest(
                rawHoldToken, null, null, null, null, null, null
        );

        BookingConfirmResponse response = service.confirmBooking(bookingId, req, customerId);

        assertThat(response.booking().status()).isEqualTo(BookingStatus.CONFIRMED);
        assertThat(response.booking().guestName()).isEqualTo("Trần Thị Lan");
        assertThat(response.booking().guestEmail()).isEqualTo("lan@datcho.vn");
        assertThat(response.booking().guestPhone()).isEqualTo("0912345678");
    }

    @Test
    void confirmBooking_alreadyConfirmed_throwsBookingAlreadyConfirmed409() {
        heldBooking.setStatus(BookingStatus.CONFIRMED);
        heldBooking.setConfirmedAt(fixedNow.minusSeconds(10));
        when(bookingRepository.findByIdForUpdate(bookingId)).thenReturn(Optional.of(heldBooking));

        ConfirmBookingRequest req = new ConfirmBookingRequest(
                rawHoldToken, "Nguyễn Minh", "0909888777", null, null, null, null
        );

        assertThatThrownBy(() -> service.confirmBooking(bookingId, req, null))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.BOOKING_ALREADY_CONFIRMED);
    }

    @Test
    void releaseHold_validHoldToken_cancelsHeldBookingAndWritesEvent() {
        when(bookingRepository.findByIdForUpdate(bookingId)).thenReturn(Optional.of(heldBooking));
        when(bookingRepository.saveAndFlush(any(Booking.class))).thenAnswer(inv -> inv.getArgument(0));

        service.releaseHold(bookingId, rawHoldToken, null);

        assertThat(heldBooking.getStatus()).isEqualTo(BookingStatus.CANCELLED);
        assertThat(heldBooking.getCancelledBy()).isEqualTo(CancelledBy.CUSTOMER);
        assertThat(heldBooking.getHoldTokenHash()).isNull();
        verify(bookingEventRepository).save(any(BookingEvent.class));
    }

    @Test
    void getByManageToken_validToken_returnsDetailWithFreeCancelWindowMetadata() {
        String rawManageToken = "manage-token-secret-xyz";
        heldBooking.setStatus(BookingStatus.CONFIRMED);
        heldBooking.setConfirmedAt(fixedNow.minusSeconds(60));
        heldBooking.setManageTokenHash(HashUtils.sha256Hex(rawManageToken));
        heldBooking.setGuestName("Nguyễn Minh");
        heldBooking.setGuestPhone("0909888777");

        stubVenueResourceAndPolicy(2);
        when(bookingRepository.findByManageTokenHash(HashUtils.sha256Hex(rawManageToken)))
                .thenReturn(Optional.of(heldBooking));

        PublicBookingDetailResponse detail = service.getByManageToken(rawManageToken);

        assertThat(detail.code()).isEqualTo("DC-ABCD1234");
        assertThat(detail.venueSlug()).isEqualTo("fitzone-nguyen-trai");
        assertThat(detail.freeCancelHours()).isEqualTo(2);
        assertThat(detail.canCancel()).isTrue();
        assertThat(detail.freeCancelEligible()).isTrue();
    }

    @Test
    void getByManageToken_unknownToken_throwsBookingNotFound404() {
        when(bookingRepository.findByManageTokenHash(any())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getByManageToken("invalid-token"))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.BOOKING_NOT_FOUND);
    }

    @Test
    void cancelByManageToken_beforeFreeCancelDeadline_cancelsBookingWritesEventAndOutbox() {
        String rawManageToken = "manage-token-secret-xyz";
        heldBooking.setStatus(BookingStatus.CONFIRMED);
        heldBooking.setConfirmedAt(fixedNow.minusSeconds(60));
        heldBooking.setManageTokenHash(HashUtils.sha256Hex(rawManageToken));
        heldBooking.setGuestName("Nguyễn Minh");
        heldBooking.setGuestEmail("minh@example.com");

        stubVenueResourceAndPolicy(2); // startAt 16:00 -> deadline 14:00; fixedNow is 10:00 -> eligible!
        when(bookingRepository.findByManageTokenHashForUpdate(HashUtils.sha256Hex(rawManageToken)))
                .thenReturn(Optional.of(heldBooking));
        when(bookingRepository.saveAndFlush(any(Booking.class))).thenAnswer(inv -> inv.getArgument(0));

        PublicBookingDetailResponse cancelled = service.cancelByManageToken(
                rawManageToken, new CancelPublicBookingRequest("Bận đột xuất")
        );

        assertThat(cancelled.status()).isEqualTo(BookingStatus.CANCELLED);
        assertThat(cancelled.cancelledBy()).isEqualTo(CancelledBy.CUSTOMER);
        assertThat(cancelled.cancelReason()).isEqualTo("Bận đột xuất");
        assertThat(cancelled.canCancel()).isFalse();

        verify(bookingEventRepository).save(any(BookingEvent.class));
        verify(emailOutboxRepository).save(any(EmailOutbox.class));
    }

    @Test
    void cancelByManageToken_afterFreeCancelDeadline_throwsCancellationDeadlinePassed400() {
        String rawManageToken = "manage-token-secret-xyz";
        heldBooking.setStatus(BookingStatus.CONFIRMED);
        heldBooking.setConfirmedAt(fixedNow.minusSeconds(60));
        heldBooking.setManageTokenHash(HashUtils.sha256Hex(rawManageToken));
        // startAt is 16:00, freeCancelHours = 8 -> deadline is 08:00; fixedNow is 10:00 -> past deadline!

        stubVenueResourceAndPolicy(8);
        when(bookingRepository.findByManageTokenHashForUpdate(HashUtils.sha256Hex(rawManageToken)))
                .thenReturn(Optional.of(heldBooking));

        assertThatThrownBy(() -> service.cancelByManageToken(rawManageToken, new CancelPublicBookingRequest("Trễ")))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.CANCELLATION_DEADLINE_PASSED);
    }

    @Test
    void cancelByManageToken_alreadyCheckedIn_throwsInvalidBookingStatus409() {
        String rawManageToken = "manage-token-secret-xyz";
        heldBooking.setStatus(BookingStatus.CONFIRMED);
        heldBooking.setConfirmedAt(fixedNow.minusSeconds(300));
        heldBooking.setCheckedInAt(fixedNow.minusSeconds(30));
        heldBooking.setManageTokenHash(HashUtils.sha256Hex(rawManageToken));

        when(bookingRepository.findByManageTokenHashForUpdate(HashUtils.sha256Hex(rawManageToken)))
                .thenReturn(Optional.of(heldBooking));

        assertThatThrownBy(() -> service.cancelByManageToken(rawManageToken, null))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_BOOKING_STATUS);
    }

    @Test
    void confirmBooking_depositRequiredAndUnpaid_throwsDepositPaymentRequired400() {
        stubVenueResourceAndPolicy(2);
        heldBooking.setDepositRequired(60_000L);
        when(bookingRepository.findByIdForUpdate(bookingId)).thenReturn(Optional.of(heldBooking));
        when(bookingPaymentSummaryRepository.findByBookingId(bookingId))
                .thenReturn(Optional.of(new BookingPaymentSummary(bookingId, 0L, "UNPAID")));

        ConfirmBookingRequest req = new ConfirmBookingRequest(
                rawHoldToken, "Nguyễn Minh", "0909888777", "minh@example.com", (short) 4, null, null
        );

        assertThatThrownBy(() -> service.confirmBooking(bookingId, req, null))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.DEPOSIT_PAYMENT_REQUIRED);
    }

    @Test
    void claimConfirmedTicket_afterPaymentConfirmation_rotatesManageTokenAndClearsHoldToken() {
        stubVenueResourceAndPolicy(2);
        heldBooking.setStatus(BookingStatus.CONFIRMED);
        heldBooking.setConfirmedAt(fixedNow.minusSeconds(10));
        heldBooking.setHoldExpiresAt(null);
        heldBooking.setGuestName("Nguyễn Minh");
        heldBooking.setGuestPhone("0909888777");
        heldBooking.setDepositRequired(60_000L);

        when(bookingRepository.findByIdForUpdate(bookingId)).thenReturn(Optional.of(heldBooking));
        when(bookingRepository.saveAndFlush(any(Booking.class))).thenAnswer(inv -> inv.getArgument(0));
        when(bookingPaymentSummaryRepository.findByBookingId(bookingId))
                .thenReturn(Optional.of(new BookingPaymentSummary(bookingId, 60_000L, "DEPOSIT_PAID")));

        BookingConfirmResponse res = service.claimConfirmedTicket(bookingId, rawHoldToken, null);

        assertThat(res.manageToken()).isNotBlank();
        assertThat(res.booking().netPaid()).isEqualTo(60_000L);
        assertThat(res.booking().paymentStatus()).isEqualTo("DEPOSIT_PAID");
        assertThat(heldBooking.getHoldTokenHash()).isNull();
        assertThat(heldBooking.getManageTokenHash()).isEqualTo(HashUtils.sha256Hex(res.manageToken()));
    }

    private void stubVenueResourceAndPolicy(int freeCancelHours) {
        lenient().when(venueRepository.findById(venueId)).thenReturn(Optional.of(venue));
        lenient().when(resourceRepository.findById(resourceId)).thenReturn(Optional.of(resource));
        lenient().when(resourceTypeRepository.findById(typeId)).thenReturn(Optional.of(badmintonType));
        lenient().when(bookingPolicyRepository.findByVenueIdAndResourceTypeIdAndTenantId(venueId, typeId, tenantId))
                .thenReturn(Optional.of(BookingPolicy.builder()
                        .freeCancelHours(freeCancelHours)
                        .requireLogin(false)
                        .build()));
    }
}
