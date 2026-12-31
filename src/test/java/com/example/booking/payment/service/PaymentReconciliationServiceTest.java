package com.example.booking.payment.service;

import com.example.booking.audit.service.AuditLogService;
import com.example.booking.booking.entity.Booking;
import com.example.booking.booking.entity.BookingEvent;
import com.example.booking.booking.entity.enums.BookingActorType;
import com.example.booking.booking.entity.enums.BookingStatus;
import com.example.booking.booking.repository.BookingEventRepository;
import com.example.booking.booking.repository.BookingRepository;
import com.example.booking.common.exception.AppException;
import com.example.booking.common.exception.ErrorCode;
import com.example.booking.notification.repository.EmailOutboxRepository;
import com.example.booking.payment.config.PayOsProperties;
import com.example.booking.payment.config.VnPayProperties;
import com.example.booking.payment.dto.*;
import com.example.booking.payment.entity.Payment;
import com.example.booking.payment.entity.enums.PaymentKind;
import com.example.booking.payment.entity.enums.PaymentMethod;
import com.example.booking.payment.entity.enums.PaymentStatus;
import com.example.booking.payment.repository.BookingPaymentSummaryRepository;
import com.example.booking.payment.repository.PaymentRepository;
import com.example.booking.payment.util.PayOsSignatureUtils;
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
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PaymentReconciliationServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-30T10:05:00Z");
    private static final String PAYOS_CHECKSUM = "payos-unit-test-checksum-secret-123456";

    @Mock
    private PaymentRepository paymentRepository;
    @Mock
    private BookingPaymentSummaryRepository bookingPaymentSummaryRepository;
    @Mock
    private BookingRepository bookingRepository;
    @Mock
    private BookingEventRepository bookingEventRepository;
    @Mock
    private VenueRepository venueRepository;
    @Mock
    private ResourceRepository resourceRepository;
    @Mock
    private EmailOutboxRepository emailOutboxRepository;
    @Mock
    private AuditLogService auditLogService;

    private PayOsProperties payOsProperties;
    private VnPayProperties vnPayProperties;
    private PaymentReconciliationService service;

    @BeforeEach
    void setUp() {
        payOsProperties = new PayOsProperties(
                true, "https://api-merchant.payos.vn", "cid", "apikey", PAYOS_CHECKSUM,
                "http://localhost:3000/return", "http://localhost:3000/cancel", 5000, 10000
        );
        vnPayProperties = new VnPayProperties(
                true, "https://sandbox.vnpayment.vn/paymentv2/vpcpay.html", "TESTTMN01",
                "VNPAYSECRETKEY123456", "http://localhost:3000/return", "2.1.0"
        );
        service = new PaymentReconciliationService(
                paymentRepository,
                bookingPaymentSummaryRepository,
                bookingRepository,
                bookingEventRepository,
                venueRepository,
                resourceRepository,
                emailOutboxRepository,
                auditLogService,
                payOsProperties,
                vnPayProperties,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void confirmPendingPayment_marksSucceededAutoConfirmsHeldBookingAndSyncsView() {
        UUID tenantId = UUID.randomUUID();
        UUID staffId = UUID.randomUUID();
        Booking booking = heldBooking(tenantId, 200_000L, 60_000L);
        Payment payment = pendingPayment(booking, PaymentKind.DEPOSIT, PaymentMethod.VIETQR, 60_000L, "VQR-1");

        when(paymentRepository.findByIdAndTenantIdForUpdate(payment.getId(), tenantId)).thenReturn(Optional.of(payment));
        when(bookingRepository.findByIdAndTenantIdForUpdate(booking.getId(), tenantId)).thenReturn(Optional.of(booking));
        when(paymentRepository.saveAndFlush(any(Payment.class))).thenAnswer(inv -> inv.getArgument(0));
        when(bookingRepository.saveAndFlush(any(Booking.class))).thenAnswer(inv -> inv.getArgument(0));
        when(bookingPaymentSummaryRepository.findByBookingId(booking.getId()))
                .thenReturn(Optional.of(new BookingPaymentSummary(booking.getId(), 60_000L, "DEPOSIT_PAID")));
        when(paymentRepository.findAllByBookingIdAndTenantIdOrderByCreatedAtDesc(booking.getId(), tenantId))
                .thenReturn(List.of(payment));
        when(venueRepository.findById(booking.getVenueId()))
                .thenReturn(Optional.of(Venue.builder().id(booking.getVenueId()).name("FitZone").build()));
        when(resourceRepository.findById(booking.getResourceId()))
                .thenReturn(Optional.of(Resource.builder().id(booking.getResourceId()).name("Sân 01").build()));

        PaymentActionResponse res = service.confirmPendingPayment(
                tenantId, staffId, BookingActorType.STAFF, payment.getId(),
                new ConfirmPaymentRequest(null, "Đã thấy tiền về MB Bank")
        );

        assertThat(res.alreadyProcessed()).isFalse();
        assertThat(res.payment().status()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(res.payment().paidAt()).isEqualTo(NOW);
        assertThat(booking.getStatus()).isEqualTo(BookingStatus.CONFIRMED);
        assertThat(booking.getConfirmedAt()).isEqualTo(NOW);
        assertThat(booking.getManageTokenHash()).isNotBlank();
        assertThat(res.overview().netPaid()).isEqualTo(60_000L);
        assertThat(res.overview().remainingAmount()).isEqualTo(140_000L);
        assertThat(res.overview().paymentStatus()).isEqualTo("DEPOSIT_PAID");
        verify(bookingEventRepository, times(2)).save(any(BookingEvent.class));
        verify(emailOutboxRepository).save(any());
    }

    @Test
    void confirmPendingPayment_alreadySucceeded_isIdempotentNoOp() {
        UUID tenantId = UUID.randomUUID();
        UUID staffId = UUID.randomUUID();
        Booking booking = confirmedBooking(tenantId, 200_000L, 60_000L);
        Payment payment = pendingPayment(booking, PaymentKind.DEPOSIT, PaymentMethod.VIETQR, 60_000L, "VQR-1");
        payment.setStatus(PaymentStatus.SUCCEEDED);
        payment.setPaidAt(NOW.minusSeconds(60));

        when(paymentRepository.findByIdAndTenantIdForUpdate(payment.getId(), tenantId)).thenReturn(Optional.of(payment));
        when(bookingRepository.findByIdAndTenantIdForUpdate(booking.getId(), tenantId)).thenReturn(Optional.of(booking));
        when(bookingPaymentSummaryRepository.findByBookingId(booking.getId()))
                .thenReturn(Optional.of(new BookingPaymentSummary(booking.getId(), 60_000L, "DEPOSIT_PAID")));
        when(paymentRepository.findAllByBookingIdAndTenantIdOrderByCreatedAtDesc(booking.getId(), tenantId))
                .thenReturn(List.of(payment));

        PaymentActionResponse res = service.confirmPendingPayment(
                tenantId, staffId, BookingActorType.STAFF, payment.getId(), null
        );

        assertThat(res.alreadyProcessed()).isTrue();
        verify(paymentRepository, never()).saveAndFlush(any());
        verify(bookingEventRepository, never()).save(any());
    }

    @Test
    void refundBookingPayment_exceedsNetPaid_throwsInvalidPaymentAmount() {
        UUID tenantId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        Booking booking = confirmedBooking(tenantId, 200_000L, 60_000L);

        when(bookingRepository.findByIdAndTenantIdForUpdate(booking.getId(), tenantId)).thenReturn(Optional.of(booking));
        when(bookingPaymentSummaryRepository.findByBookingId(booking.getId()))
                .thenReturn(Optional.of(new BookingPaymentSummary(booking.getId(), 60_000L, "DEPOSIT_PAID")));

        RefundPaymentRequest req = new RefundPaymentRequest(PaymentMethod.VIETQR, 80_000L, "Hoàn quá số đã thu", null);

        assertThatThrownBy(() -> service.refundBookingPayment(
                tenantId, ownerId, BookingActorType.OWNER, booking.getId(), req
        ))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_PAYMENT_AMOUNT);
    }

    @Test
    void reconcilePayOsWebhook_invalidSignature_throws401AndTouchesNothing() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("orderCode", 173557000012345L);
        data.put("amount", 60000);
        data.put("description", "DATCHO DC-TEST");

        PayOsWebhookRequest req = new PayOsWebhookRequest("00", "success", true, data, "deadbeef".repeat(8));

        assertThatThrownBy(() -> service.reconcilePayOsWebhook(req))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_WEBHOOK_SIGNATURE);
        verifyNoInteractions(paymentRepository, bookingRepository);
    }

    @Test
    void reconcilePayOsWebhook_validTestPingOrderCode123_returnsTestPingOk() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("orderCode", 123);
        data.put("amount", 3000);
        data.put("description", "VQRIO123");
        data.put("code", "00");
        data.put("desc", "Thành công");
        String sig = PayOsSignatureUtils.signSortedData(data, PAYOS_CHECKSUM);

        WebhookReconcileResponse res = service.reconcilePayOsWebhook(
                new PayOsWebhookRequest("00", "success", true, data, sig)
        );

        assertThat(res.processed()).isTrue();
        assertThat(res.testPing()).isTrue();
        verifyNoInteractions(paymentRepository);
    }

    @Test
    void reconcilePayOsWebhook_duplicateCallOnSucceededPayment_isIdempotent() {
        UUID tenantId = UUID.randomUUID();
        Booking booking = confirmedBooking(tenantId, 200_000L, 60_000L);
        Payment payment = pendingPayment(booking, PaymentKind.DEPOSIT, PaymentMethod.VIETQR, 60_000L, "173557000012345");
        payment.setStatus(PaymentStatus.SUCCEEDED);
        payment.setPaidAt(NOW.minusSeconds(20));

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("orderCode", 173557000012345L);
        data.put("amount", 60000);
        data.put("description", "DATCHO " + booking.getCode());
        data.put("reference", "FT263649182736");
        data.put("code", "00");
        String sig = PayOsSignatureUtils.signSortedData(data, PAYOS_CHECKSUM);

        when(paymentRepository.findByMethodAndProviderTxnRefForUpdate(PaymentMethod.VIETQR, "173557000012345"))
                .thenReturn(Optional.of(payment));
        when(bookingRepository.findByIdForUpdate(booking.getId())).thenReturn(Optional.of(booking));
        when(bookingPaymentSummaryRepository.findByBookingId(booking.getId()))
                .thenReturn(Optional.of(new BookingPaymentSummary(booking.getId(), 60_000L, "DEPOSIT_PAID")));

        WebhookReconcileResponse res = service.reconcilePayOsWebhook(
                new PayOsWebhookRequest("00", "success", true, data, sig)
        );

        assertThat(res.processed()).isTrue();
        assertThat(res.alreadyProcessed()).isTrue();
        assertThat(res.netPaid()).isEqualTo(60_000L);
        verify(paymentRepository, never()).saveAndFlush(any());
        verify(bookingEventRepository, never()).save(any());
    }

    @Test
    void reconcilePayOsWebhook_underpaidAmount_rejectsWithoutConfirming() {
        UUID tenantId = UUID.randomUUID();
        Booking booking = heldBooking(tenantId, 200_000L, 60_000L);
        Payment payment = pendingPayment(booking, PaymentKind.DEPOSIT, PaymentMethod.VIETQR, 60_000L, "173557000099999");

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("orderCode", 173557000099999L);
        data.put("amount", 10000);
        data.put("description", "DATCHO " + booking.getCode());
        data.put("code", "00");
        String sig = PayOsSignatureUtils.signSortedData(data, PAYOS_CHECKSUM);

        when(paymentRepository.findByMethodAndProviderTxnRefForUpdate(PaymentMethod.VIETQR, "173557000099999"))
                .thenReturn(Optional.of(payment));

        assertThatThrownBy(() -> service.reconcilePayOsWebhook(
                new PayOsWebhookRequest("00", "success", true, data, sig)
        ))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_PAYMENT_AMOUNT);
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(booking.getStatus()).isEqualTo(BookingStatus.HELD);
    }

    @Test
    void reconcilePayOsWebhook_latePaymentOnExpiredBooking_recordsMoneyWithoutForceConfirming() {
        UUID tenantId = UUID.randomUUID();
        Booking expiredBooking = heldBooking(tenantId, 200_000L, 60_000L);
        expiredBooking.setStatus(BookingStatus.EXPIRED);
        Payment payment = pendingPayment(expiredBooking, PaymentKind.DEPOSIT, PaymentMethod.VIETQR, 60_000L, "173557000077777");

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("orderCode", 173557000077777L);
        data.put("amount", 60000);
        data.put("description", "DATCHO " + expiredBooking.getCode());
        data.put("reference", "FT_LATE_01");
        data.put("code", "00");
        String sig = PayOsSignatureUtils.signSortedData(data, PAYOS_CHECKSUM);

        when(paymentRepository.findByMethodAndProviderTxnRefForUpdate(PaymentMethod.VIETQR, "173557000077777"))
                .thenReturn(Optional.of(payment));
        when(bookingRepository.findByIdForUpdate(expiredBooking.getId())).thenReturn(Optional.of(expiredBooking));
        when(paymentRepository.saveAndFlush(any(Payment.class))).thenAnswer(inv -> inv.getArgument(0));
        when(bookingPaymentSummaryRepository.findByBookingId(expiredBooking.getId()))
                .thenReturn(Optional.of(new BookingPaymentSummary(expiredBooking.getId(), 60_000L, "DEPOSIT_PAID")));

        WebhookReconcileResponse res = service.reconcilePayOsWebhook(
                new PayOsWebhookRequest("00", "success", true, data, sig)
        );

        assertThat(res.processed()).isTrue();
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(expiredBooking.getStatus()).isEqualTo(BookingStatus.EXPIRED);
        verify(bookingRepository, never()).saveAndFlush(any());
        verify(bookingEventRepository, atLeastOnce()).save(any(BookingEvent.class));
    }

    @Test
    void reconcileVnPayIpn_latePaymentOnExpiredBooking_recordsAfterExpiryEventWithoutForceConfirming() {
        UUID tenantId = UUID.randomUUID();
        Booking expiredBooking = heldBooking(tenantId, 200_000L, 60_000L);
        expiredBooking.setStatus(BookingStatus.EXPIRED);
        Payment payment = pendingPayment(expiredBooking, PaymentKind.DEPOSIT, PaymentMethod.VNPAY, 60_000L, "VNP-LATE-01");

        Map<String, String> params = new TreeMap<>();
        params.put("vnp_Amount", "6000000");
        params.put("vnp_ResponseCode", "00");
        params.put("vnp_TmnCode", "TESTTMN01");
        params.put("vnp_TransactionNo", "998877");
        params.put("vnp_TransactionStatus", "00");
        params.put("vnp_TxnRef", "VNP-LATE-01");
        String hashData = params.entrySet().stream()
                .map(e -> e.getKey() + "=" + e.getValue())
                .collect(java.util.stream.Collectors.joining("&"));
        params.put("vnp_SecureHash", com.example.booking.payment.util.VnPayUrlBuilder.hmacSha512Hex(hashData, vnPayProperties.hashSecret()));

        when(paymentRepository.findByMethodAndProviderTxnRefForUpdate(PaymentMethod.VNPAY, "VNP-LATE-01"))
                .thenReturn(Optional.of(payment));
        when(bookingRepository.findByIdForUpdate(expiredBooking.getId())).thenReturn(Optional.of(expiredBooking));
        when(paymentRepository.saveAndFlush(any(Payment.class))).thenAnswer(inv -> inv.getArgument(0));
        when(bookingPaymentSummaryRepository.findByBookingId(expiredBooking.getId()))
                .thenReturn(Optional.of(new BookingPaymentSummary(expiredBooking.getId(), 60_000L, "DEPOSIT_PAID")));

        VnPayIpnResponse res = service.reconcileVnPayIpn(params);

        assertThat(res.rspCode()).isEqualTo("00");
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(expiredBooking.getStatus()).isEqualTo(BookingStatus.EXPIRED);
        verify(bookingRepository, never()).saveAndFlush(any());
        verify(bookingEventRepository, times(2)).save(any(BookingEvent.class));
    }

    private Booking heldBooking(UUID tenantId, long priceTotal, long depositRequired) {
        return Booking.builder()
                .id(UUID.randomUUID())
                .tenantId(tenantId)
                .venueId(UUID.randomUUID())
                .resourceId(UUID.randomUUID())
                .code("DC-PAY19001")
                .status(BookingStatus.HELD)
                .guestName("Nguyễn An")
                .guestPhone("0912345678")
                .guestEmail("an@example.com")
                .priceTotal(priceTotal)
                .depositRequired(depositRequired)
                .holdExpiresAt(NOW.plusSeconds(300))
                .holdTokenHash("a".repeat(64))
                .startAt(NOW.plusSeconds(3600))
                .endAt(NOW.plusSeconds(7200))
                .build();
    }

    private Booking confirmedBooking(UUID tenantId, long priceTotal, long depositRequired) {
        Booking b = heldBooking(tenantId, priceTotal, depositRequired);
        b.setStatus(BookingStatus.CONFIRMED);
        b.setConfirmedAt(NOW.minusSeconds(120));
        b.setHoldExpiresAt(null);
        return b;
    }

    private Payment pendingPayment(Booking b, PaymentKind kind, PaymentMethod method, long amount, String ref) {
        return Payment.builder()
                .id(UUID.randomUUID())
                .tenantId(b.getTenantId())
                .bookingId(b.getId())
                .kind(kind)
                .method(method)
                .amount(amount)
                .status(PaymentStatus.PENDING)
                .providerTxnRef(ref)
                .providerPayload(new LinkedHashMap<>(Map.of("provider", "PAYOS", "transferContent", "DATCHO " + b.getCode())))
                .createdAt(NOW.minusSeconds(60))
                .build();
    }
}
