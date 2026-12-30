package com.example.booking.payment.service;

import com.example.booking.auth.repository.AppUserRepository;
import com.example.booking.booking.entity.Booking;
import com.example.booking.booking.entity.enums.BookingActorType;
import com.example.booking.booking.entity.enums.BookingStatus;
import com.example.booking.booking.repository.BookingEventRepository;
import com.example.booking.booking.repository.BookingRepository;
import com.example.booking.common.exception.AppException;
import com.example.booking.common.exception.ErrorCode;
import com.example.booking.common.util.HashUtils;
import com.example.booking.customerflag.service.CustomerFlagService;
import com.example.booking.payment.config.PayOsProperties;
import com.example.booking.payment.config.VnPayProperties;
import com.example.booking.payment.dto.CreateManagePaymentRequest;
import com.example.booking.payment.dto.CreatePublicPaymentRequest;
import com.example.booking.payment.dto.PaymentResponse;
import com.example.booking.payment.entity.Payment;
import com.example.booking.payment.entity.enums.PaymentKind;
import com.example.booking.payment.entity.enums.PaymentMethod;
import com.example.booking.payment.entity.enums.PaymentStatus;
import com.example.booking.payment.gateway.PayOsGatewayClient;
import com.example.booking.payment.repository.PaymentRepository;
import com.example.booking.resource.entity.Resource;
import com.example.booking.resource.repository.ResourceRepository;
import com.example.booking.venue.entity.Venue;
import com.example.booking.venue.repository.VenueRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PaymentInitServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-30T10:00:00Z");

    @Mock
    private BookingRepository bookingRepository;
    @Mock
    private BookingEventRepository bookingEventRepository;
    @Mock
    private VenueRepository venueRepository;
    @Mock
    private ResourceRepository resourceRepository;
    @Mock
    private AppUserRepository appUserRepository;
    @Mock
    private PaymentRepository paymentRepository;
    @Mock
    private CustomerFlagService customerFlagService;
    @Mock
    private PayOsGatewayClient payOsGatewayClient;

    private PayOsProperties disabledPayOs;
    private VnPayProperties disabledVnPay;
    private PaymentInitService service;

    @BeforeEach
    void setUp() {
        disabledPayOs = new PayOsProperties(false, "https://api-merchant.payos.vn", "", "", "", "", "", 5000, 10000);
        disabledVnPay = new VnPayProperties(false, "https://sandbox.vnpayment.vn/paymentv2/vpcpay.html", "", "", "", "2.1.0");
        service = new PaymentInitService(
                bookingRepository,
                bookingEventRepository,
                venueRepository,
                resourceRepository,
                appUserRepository,
                paymentRepository,
                customerFlagService,
                payOsGatewayClient,
                disabledPayOs,
                disabledVnPay,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
        lenient().when(customerFlagService.evaluateForTenant(any(), any(), any()))
                .thenReturn(CustomerFlagService.CustomerFlagEvaluation.none());
    }

    @Test
    void initializePublicPayment_directVietQrFallback_generatesDynamicEmvcoQrWithBookingCode() {
        String rawHoldToken = "valid-hold-token";
        Booking booking = heldBooking(rawHoldToken, 200_000L, 60_000L);
        Venue venue = venueWithBank(booking.getTenantId(), booking.getVenueId());
        Resource resource = Resource.builder().id(booking.getResourceId()).name("Sân 01").capacity(4).build();

        when(bookingRepository.findByIdForUpdate(booking.getId())).thenReturn(Optional.of(booking));
        when(venueRepository.findById(booking.getVenueId())).thenReturn(Optional.of(venue));
        when(resourceRepository.findById(booking.getResourceId())).thenReturn(Optional.of(resource));
        when(paymentRepository.findFirstByBookingIdAndKindAndMethodAndStatusOrderByCreatedAtDesc(
                booking.getId(), PaymentKind.DEPOSIT, PaymentMethod.VIETQR, PaymentStatus.PENDING
        )).thenReturn(Optional.empty());
        when(paymentRepository.existsByMethodAndProviderTxnRef(eq(PaymentMethod.VIETQR), any())).thenReturn(false);
        when(paymentRepository.save(any(Payment.class))).thenAnswer(inv -> {
            Payment p = inv.getArgument(0);
            p.setId(UUID.randomUUID());
            return p;
        });

        CreatePublicPaymentRequest req = new CreatePublicPaymentRequest(
                rawHoldToken, PaymentMethod.VIETQR, null,
                "Nguyễn An", "0912345678", "an@example.com", (short) 4, null, null
        );

        PaymentResponse res = service.initializePublicPayment(booking.getId(), req, null);

        assertThat(res.kind()).isEqualTo(PaymentKind.DEPOSIT);
        assertThat(res.method()).isEqualTo(PaymentMethod.VIETQR);
        assertThat(res.amount()).isEqualTo(60_000L);
        assertThat(res.status()).isEqualTo(PaymentStatus.PENDING);
        assertThat(res.provider()).isEqualTo("DIRECT_VIETQR");
        assertThat(res.transferContent()).contains(booking.getCode());
        assertThat(res.qrCode()).startsWith("000201010212").contains("970422").contains("462005492005");
        assertThat(res.qrImageUrl()).contains("970422-462005492005");
        assertThat(res.bankShortName()).isEqualTo("MB");
        assertThat(res.reused()).isFalse();
        assertThat(booking.getGuestName()).isEqualTo("Nguyễn An");
        verify(payOsGatewayClient, never()).createPaymentLink(any());
    }

    @Test
    void initializePublicPayment_whenPayOsConfigured_callsPayOsGatewayAndSavesOrderCode() {
        PayOsProperties enabledPayOs = new PayOsProperties(
                true,
                "https://api-merchant.payos.vn",
                "client-123",
                "api-key-456",
                "checksum-789",
                "http://localhost:3000/thanh-toan/ket-qua",
                "http://localhost:3000/thanh-toan/ket-qua",
                5000,
                10000
        );
        service = new PaymentInitService(
                bookingRepository, bookingEventRepository, venueRepository, resourceRepository,
                appUserRepository, paymentRepository, customerFlagService, payOsGatewayClient,
                enabledPayOs, disabledVnPay, Clock.fixed(NOW, ZoneOffset.UTC)
        );

        String rawHoldToken = "payos-hold-token";
        Booking booking = heldBooking(rawHoldToken, 200_000L, 60_000L);
        Venue venue = Venue.builder().id(booking.getVenueId()).tenantId(booking.getTenantId()).name("FitZone").build();
        Resource resource = Resource.builder().id(booking.getResourceId()).name("Sân 01").capacity(4).build();

        when(bookingRepository.findByIdForUpdate(booking.getId())).thenReturn(Optional.of(booking));
        when(venueRepository.findById(booking.getVenueId())).thenReturn(Optional.of(venue));
        when(resourceRepository.findById(booking.getResourceId())).thenReturn(Optional.of(resource));
        when(paymentRepository.findFirstByBookingIdAndKindAndMethodAndStatusOrderByCreatedAtDesc(
                booking.getId(), PaymentKind.DEPOSIT, PaymentMethod.VIETQR, PaymentStatus.PENDING
        )).thenReturn(Optional.empty());
        when(paymentRepository.existsByMethodAndProviderTxnRef(eq(PaymentMethod.VIETQR), any())).thenReturn(false);
        when(payOsGatewayClient.createPaymentLink(any())).thenAnswer(inv -> {
            PayOsGatewayClient.PayOsCreateLinkCommand cmd = inv.getArgument(0);
            return new PayOsGatewayClient.PayOsPaymentLinkResult(
                    cmd.orderCode(),
                    "pl_payos_001",
                    "https://pay.payos.vn/web/pl_payos_001",
                    "000201010212PAYOSQR6304ABCD",
                    "970422",
                    "462005492005",
                    "LE ANH QUAN",
                    "PENDING"
            );
        });
        when(paymentRepository.save(any(Payment.class))).thenAnswer(inv -> {
            Payment p = inv.getArgument(0);
            p.setId(UUID.randomUUID());
            return p;
        });

        CreatePublicPaymentRequest req = new CreatePublicPaymentRequest(
                rawHoldToken, PaymentMethod.VIETQR, PaymentKind.DEPOSIT,
                "Nguyễn An", "0912345678", "an@example.com", (short) 2, null, null
        );

        PaymentResponse res = service.initializePublicPayment(booking.getId(), req, null);

        assertThat(res.provider()).isEqualTo("PAYOS");
        assertThat(res.qrCode()).isEqualTo("000201010212PAYOSQR6304ABCD");
        assertThat(res.checkoutUrl()).isEqualTo("https://pay.payos.vn/web/pl_payos_001");
        assertThat(res.bankBin()).isEqualTo("970422");
        assertThat(res.bankAccountNo()).isEqualTo("462005492005");
        assertThat(res.providerTxnRef()).matches("^\\d+$");
        verify(payOsGatewayClient).createPaymentLink(any());
    }

    @Test
    void initializePublicPayment_existingPendingMatchingPayment_reusesWithoutCallingGatewayAgain() {
        String rawHoldToken = "reuse-token";
        Booking booking = heldBooking(rawHoldToken, 200_000L, 60_000L);
        booking.setGuestName("Nguyễn An");
        booking.setGuestPhone("0912345678");
        Venue venue = venueWithBank(booking.getTenantId(), booking.getVenueId());
        Resource resource = Resource.builder().id(booking.getResourceId()).name("Sân 01").capacity(4).build();

        Payment existing = Payment.builder()
                .id(UUID.randomUUID())
                .tenantId(booking.getTenantId())
                .bookingId(booking.getId())
                .kind(PaymentKind.DEPOSIT)
                .method(PaymentMethod.VIETQR)
                .amount(60_000L)
                .status(PaymentStatus.PENDING)
                .providerTxnRef("1735570000999")
                .providerPayload(Map.of(
                        "provider", "PAYOS",
                        "qrCode", "EXISTING_QR",
                        "checkoutUrl", "https://pay.payos.vn/web/existing",
                        "bankBin", "970422",
                        "bankAccountNo", "462005492005",
                        "bankAccountName", "LE ANH QUAN",
                        "transferContent", "DATCHO " + booking.getCode()
                ))
                .createdAt(NOW.minusSeconds(30))
                .build();

        when(bookingRepository.findByIdForUpdate(booking.getId())).thenReturn(Optional.of(booking));
        when(venueRepository.findById(booking.getVenueId())).thenReturn(Optional.of(venue));
        when(resourceRepository.findById(booking.getResourceId())).thenReturn(Optional.of(resource));
        when(paymentRepository.findFirstByBookingIdAndKindAndMethodAndStatusOrderByCreatedAtDesc(
                booking.getId(), PaymentKind.DEPOSIT, PaymentMethod.VIETQR, PaymentStatus.PENDING
        )).thenReturn(Optional.of(existing));

        CreatePublicPaymentRequest req = new CreatePublicPaymentRequest(
                rawHoldToken, PaymentMethod.VIETQR, PaymentKind.DEPOSIT,
                null, null, null, null, null, null
        );

        PaymentResponse res = service.initializePublicPayment(booking.getId(), req, null);

        assertThat(res.id()).isEqualTo(existing.getId());
        assertThat(res.reused()).isTrue();
        assertThat(res.qrCode()).isEqualTo("EXISTING_QR");
        verify(paymentRepository, never()).save(any());
        verify(payOsGatewayClient, never()).createPaymentLink(any());
    }

    @Test
    void initializePublicPayment_directVietQrWithoutVenueBank_throwsVenueBankNotConfigured() {
        String rawHoldToken = "no-bank-token";
        Booking booking = heldBooking(rawHoldToken, 200_000L, 60_000L);
        Venue venueWithoutBank = Venue.builder().id(booking.getVenueId()).tenantId(booking.getTenantId()).name("FitZone").build();
        Resource resource = Resource.builder().id(booking.getResourceId()).name("Sân 01").capacity(4).build();

        when(bookingRepository.findByIdForUpdate(booking.getId())).thenReturn(Optional.of(booking));
        when(venueRepository.findById(booking.getVenueId())).thenReturn(Optional.of(venueWithoutBank));
        when(resourceRepository.findById(booking.getResourceId())).thenReturn(Optional.of(resource));
        when(paymentRepository.findFirstByBookingIdAndKindAndMethodAndStatusOrderByCreatedAtDesc(
                booking.getId(), PaymentKind.DEPOSIT, PaymentMethod.VIETQR, PaymentStatus.PENDING
        )).thenReturn(Optional.empty());

        CreatePublicPaymentRequest req = new CreatePublicPaymentRequest(
                rawHoldToken, PaymentMethod.VIETQR, PaymentKind.DEPOSIT,
                "Nguyễn An", "0912345678", null, null, null, null
        );

        assertThatThrownBy(() -> service.initializePublicPayment(booking.getId(), req, null))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.VENUE_BANK_NOT_CONFIGURED);
    }

    @Test
    void initializePublicPayment_cashForOnlineDeposit_throwsInvalidPaymentMethod() {
        String rawHoldToken = "cash-deposit-token";
        Booking booking = heldBooking(rawHoldToken, 200_000L, 60_000L);
        Venue venue = venueWithBank(booking.getTenantId(), booking.getVenueId());
        Resource resource = Resource.builder().id(booking.getResourceId()).name("Sân 01").capacity(4).build();

        when(bookingRepository.findByIdForUpdate(booking.getId())).thenReturn(Optional.of(booking));
        when(venueRepository.findById(booking.getVenueId())).thenReturn(Optional.of(venue));
        when(resourceRepository.findById(booking.getResourceId())).thenReturn(Optional.of(resource));

        CreatePublicPaymentRequest req = new CreatePublicPaymentRequest(
                rawHoldToken, PaymentMethod.CASH, PaymentKind.DEPOSIT,
                "Nguyễn An", "0912345678", null, null, null, null
        );

        assertThatThrownBy(() -> service.initializePublicPayment(booking.getId(), req, null))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_PAYMENT_METHOD);
    }

    @Test
    void initializePublicPayment_expiredHold_marksExpiredAndThrowsHoldExpired() {
        String rawHoldToken = "expired-token";
        Booking booking = heldBooking(rawHoldToken, 200_000L, 60_000L);
        booking.setHoldExpiresAt(NOW.minusSeconds(5));

        when(bookingRepository.findByIdForUpdate(booking.getId())).thenReturn(Optional.of(booking));

        CreatePublicPaymentRequest req = new CreatePublicPaymentRequest(
                rawHoldToken, PaymentMethod.VIETQR, PaymentKind.DEPOSIT,
                "Nguyễn An", "0912345678", null, null, null, null
        );

        assertThatThrownBy(() -> service.initializePublicPayment(booking.getId(), req, null))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.HOLD_EXPIRED);
        assertThat(booking.getStatus()).isEqualTo(BookingStatus.EXPIRED);
        verify(bookingRepository).saveAndFlush(booking);
    }

    @Test
    void initializeManagePayment_balanceVietQr_computesRemainingAmountAfterNetPaid() {
        UUID tenantId = UUID.randomUUID();
        UUID staffId = UUID.randomUUID();
        Booking booking = Booking.builder()
                .id(UUID.randomUUID())
                .tenantId(tenantId)
                .venueId(UUID.randomUUID())
                .resourceId(UUID.randomUUID())
                .code("DC-STAFF001")
                .status(BookingStatus.CONFIRMED)
                .priceTotal(200_000L)
                .depositRequired(60_000L)
                .guestName("Trần Bình")
                .guestPhone("0988777666")
                .build();
        Venue venue = venueWithBank(tenantId, booking.getVenueId());
        Resource resource = Resource.builder().id(booking.getResourceId()).name("Sân 02").build();

        when(bookingRepository.findByIdAndTenantIdForUpdate(booking.getId(), tenantId)).thenReturn(Optional.of(booking));
        when(venueRepository.findById(booking.getVenueId())).thenReturn(Optional.of(venue));
        when(resourceRepository.findById(booking.getResourceId())).thenReturn(Optional.of(resource));
        when(paymentRepository.sumNetPaidByBookingId(booking.getId())).thenReturn(60_000L);
        when(paymentRepository.findFirstByBookingIdAndKindAndMethodAndStatusOrderByCreatedAtDesc(
                booking.getId(), PaymentKind.BALANCE, PaymentMethod.VIETQR, PaymentStatus.PENDING
        )).thenReturn(Optional.empty());
        when(paymentRepository.existsByMethodAndProviderTxnRef(eq(PaymentMethod.VIETQR), any())).thenReturn(false);
        when(paymentRepository.save(any(Payment.class))).thenAnswer(inv -> {
            Payment p = inv.getArgument(0);
            p.setId(UUID.randomUUID());
            return p;
        });

        CreateManagePaymentRequest req = new CreateManagePaymentRequest(
                PaymentMethod.VIETQR, PaymentKind.BALANCE, null, "Thu phần còn lại tại sân"
        );

        PaymentResponse res = service.initializeManagePayment(tenantId, staffId, BookingActorType.STAFF, booking.getId(), req);

        assertThat(res.kind()).isEqualTo(PaymentKind.BALANCE);
        assertThat(res.amount()).isEqualTo(140_000L);
        assertThat(res.qrCode()).contains("5406140000").contains("DC-STAFF001");
    }

    private Booking heldBooking(String rawHoldToken, long priceTotal, long depositRequired) {
        return Booking.builder()
                .id(UUID.randomUUID())
                .tenantId(UUID.randomUUID())
                .venueId(UUID.randomUUID())
                .resourceId(UUID.randomUUID())
                .code("DC-AB12CD34")
                .status(BookingStatus.HELD)
                .priceTotal(priceTotal)
                .depositRequired(depositRequired)
                .holdExpiresAt(NOW.plusSeconds(600))
                .holdTokenHash(HashUtils.sha256Hex(rawHoldToken))
                .build();
    }

    private Venue venueWithBank(UUID tenantId, UUID venueId) {
        return Venue.builder()
                .id(venueId)
                .tenantId(tenantId)
                .name("Sân cầu lông FitZone")
                .bankBin("970422")
                .bankAccountNo("462005492005")
                .bankAccountName("LE ANH QUAN")
                .build();
    }
}
