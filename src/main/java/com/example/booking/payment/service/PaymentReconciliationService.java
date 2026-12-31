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
import com.example.booking.common.util.HashUtils;
import com.example.booking.notification.entity.EmailOutbox;
import com.example.booking.notification.entity.enums.EmailStatus;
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
import com.example.booking.payment.util.VnPayUrlBuilder;
import com.example.booking.resource.entity.Resource;
import com.example.booking.resource.repository.ResourceRepository;
import com.example.booking.venue.entity.Venue;
import com.example.booking.venue.repository.VenueRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.*;

/**
 * Nghiệp vụ xác nhận thu tiền / hoàn tiền tại quầy và đối soát Webhook tự động (payOS, VNPay),
 * đảm bảo idempotent tuyệt đối và đồng bộ số liệu với View {@code v_booking_payment}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentReconciliationService {

    private static final long PAYOS_TEST_PING_ORDER_CODE = 123L;

    private final PaymentRepository paymentRepository;
    private final BookingPaymentSummaryRepository bookingPaymentSummaryRepository;
    private final BookingRepository bookingRepository;
    private final BookingEventRepository bookingEventRepository;
    private final VenueRepository venueRepository;
    private final ResourceRepository resourceRepository;
    private final EmailOutboxRepository emailOutboxRepository;
    private final AuditLogService auditLogService;
    private final PayOsProperties payOsProperties;
    private final VnPayProperties vnPayProperties;
    private final Clock clock;

    @Transactional(readOnly = true)
    public BookingPaymentOverviewResponse getManagePaymentOverview(UUID tenantId, UUID bookingId) {
        requireTenantId(tenantId);
        Booking booking = bookingRepository.findByIdAndTenantId(bookingId, tenantId)
                .orElseThrow(() -> new AppException(ErrorCode.BOOKING_NOT_FOUND));
        return buildOverview(booking, tenantId);
    }

    @Transactional(readOnly = true)
    public BookingPaymentOverviewResponse getPublicPaymentStatus(
            UUID bookingId,
            String rawHoldToken,
            UUID authenticatedUserId
    ) {
        Booking booking = bookingRepository.findById(bookingId)
                .orElseThrow(() -> new AppException(ErrorCode.BOOKING_NOT_FOUND));

        verifyHoldToken(booking, rawHoldToken);
        if (booking.getCustomerUserId() != null
                && authenticatedUserId != null
                && !booking.getCustomerUserId().equals(authenticatedUserId)) {
            throw new AppException(ErrorCode.FORBIDDEN, "Bạn không có quyền xem trạng thái thanh toán đơn này");
        }

        BookingPaymentSummary summary = loadSummary(booking);
        long remaining = Math.max(0L, booking.getPriceTotal() - summary.netPaid());
        List<PaymentResponse> payments = paymentRepository.findAllByBookingIdOrderByCreatedAtDesc(booking.getId())
                .stream()
                .map(p -> PaymentResponse.from(p, booking.getCode(), false))
                .toList();

        return new BookingPaymentOverviewResponse(
                booking.getId(),
                booking.getCode(),
                booking.getStatus(),
                booking.getPriceTotal(),
                booking.getDepositRequired(),
                summary.netPaid(),
                remaining,
                summary.paymentStatus(),
                booking.getConfirmedAt(),
                payments
        );
    }

    @Transactional
    public PaymentActionResponse confirmPendingPayment(
            UUID tenantId,
            UUID actorUserId,
            BookingActorType actorType,
            UUID paymentId,
            ConfirmPaymentRequest request
    ) {
        requireTenantId(tenantId);
        Payment payment = paymentRepository.findByIdAndTenantIdForUpdate(paymentId, tenantId)
                .orElseThrow(() -> new AppException(ErrorCode.PAYMENT_NOT_FOUND));
        Booking booking = bookingRepository.findByIdAndTenantIdForUpdate(payment.getBookingId(), tenantId)
                .orElseThrow(() -> new AppException(ErrorCode.BOOKING_NOT_FOUND));

        if (payment.getStatus() == PaymentStatus.SUCCEEDED) {
            return new PaymentActionResponse(
                    PaymentResponse.from(payment, booking.getCode(), false),
                    buildOverview(booking, tenantId),
                    true
            );
        }
        if (payment.getStatus() != PaymentStatus.PENDING) {
            throw new AppException(
                    ErrorCode.INVALID_PAYMENT_STATUS,
                    "Chỉ có thể xác nhận giao dịch đang ở trạng thái chờ thanh toán (PENDING)"
            );
        }
        if (booking.getStatus() == BookingStatus.CANCELLED
                || booking.getStatus() == BookingStatus.EXPIRED
                || booking.getStatus() == BookingStatus.NO_SHOW) {
            throw new AppException(
                    ErrorCode.INVALID_BOOKING_STATUS,
                    "Không thể xác nhận thanh toán cho đơn đã hủy, hết hạn hoặc vắng mặt"
            );
        }

        Instant now = Instant.now(clock);
        String customRef = request == null ? null : trimToNull(request.providerTxnRef());
        if (customRef != null && !customRef.equals(payment.getProviderTxnRef())) {
            if (paymentRepository.existsByMethodAndProviderTxnRef(payment.getMethod(), customRef)) {
                throw new AppException(ErrorCode.DUPLICATE_PAYMENT_REFERENCE);
            }
            payment.setProviderTxnRef(customRef);
        }

        Map<String, Object> payload = mutablePayload(payment.getProviderPayload());
        payload.put("confirmedAt", now.toString());
        if (actorUserId != null) {
            payload.put("confirmedBy", actorUserId.toString());
        }
        String note = request == null ? null : trimToNull(request.note());
        if (note != null) {
            payload.put("confirmedNote", note);
        }

        payment.setStatus(PaymentStatus.SUCCEEDED);
        payment.setPaidAt(now);
        payment.setConfirmedBy(actorUserId);
        payment.setProviderPayload(payload);
        Payment savedPayment = paymentRepository.saveAndFlush(payment);

        Map<String, Object> eventDetail = new LinkedHashMap<>();
        eventDetail.put("paymentId", savedPayment.getId().toString());
        eventDetail.put("kind", savedPayment.getKind().name());
        eventDetail.put("method", savedPayment.getMethod().name());
        eventDetail.put("amount", savedPayment.getAmount());
        if (note != null) {
            eventDetail.put("note", note);
        }

        bookingEventRepository.save(BookingEvent.builder()
                .tenantId(booking.getTenantId())
                .bookingId(booking.getId())
                .eventType("PAYMENT_CONFIRMED")
                .fromStatus(booking.getStatus().name())
                .toStatus(booking.getStatus().name())
                .actorType(actorType)
                .actorUserId(actorUserId)
                .detail(eventDetail)
                .createdAt(now)
                .build());

        BookingPaymentSummary summary = loadSummary(booking);
        autoConfirmHeldBookingIfPaid(booking, savedPayment, summary.netPaid(), actorType, actorUserId, "MANUAL_CONFIRM", now);

        Map<String, Object> auditDetail = new LinkedHashMap<>();
        auditDetail.put("bookingId", booking.getId().toString());
        auditDetail.put("bookingCode", booking.getCode());
        auditDetail.put("kind", savedPayment.getKind().name());
        auditDetail.put("method", savedPayment.getMethod().name());
        auditDetail.put("amount", savedPayment.getAmount());
        if (note != null) {
            auditDetail.put("note", note);
        }
        auditLogService.record(tenantId, actorUserId, actorType.name(), "PAYMENT_CONFIRMED_MANUAL", "PAYMENT", savedPayment.getId().toString(), auditDetail);

        return new PaymentActionResponse(
                PaymentResponse.from(savedPayment, booking.getCode(), false),
                buildOverview(booking, tenantId),
                false
        );
    }

    @Transactional
    public PaymentActionResponse cancelPendingPayment(
            UUID tenantId,
            UUID actorUserId,
            BookingActorType actorType,
            UUID paymentId,
            CancelPaymentRequest request
    ) {
        requireTenantId(tenantId);
        Payment payment = paymentRepository.findByIdAndTenantIdForUpdate(paymentId, tenantId)
                .orElseThrow(() -> new AppException(ErrorCode.PAYMENT_NOT_FOUND));
        Booking booking = bookingRepository.findByIdAndTenantIdForUpdate(payment.getBookingId(), tenantId)
                .orElseThrow(() -> new AppException(ErrorCode.BOOKING_NOT_FOUND));

        if (payment.getStatus() == PaymentStatus.CANCELLED) {
            return new PaymentActionResponse(
                    PaymentResponse.from(payment, booking.getCode(), false),
                    buildOverview(booking, tenantId),
                    true
            );
        }
        if (payment.getStatus() != PaymentStatus.PENDING) {
            throw new AppException(
                    ErrorCode.INVALID_PAYMENT_STATUS,
                    "Chỉ có thể hủy giao dịch đang chờ thanh toán; giao dịch đã thu cần thực hiện hoàn tiền"
            );
        }

        Instant now = Instant.now(clock);
        String reason = request == null ? null : trimToNull(request.reason());
        Map<String, Object> payload = mutablePayload(payment.getProviderPayload());
        payload.put("cancelledAt", now.toString());
        if (reason != null) {
            payload.put("cancelReason", reason);
        }

        payment.setStatus(PaymentStatus.CANCELLED);
        payment.setProviderPayload(payload);
        Payment saved = paymentRepository.saveAndFlush(payment);

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("paymentId", saved.getId().toString());
        detail.put("amount", saved.getAmount());
        if (reason != null) {
            detail.put("reason", reason);
        }

        bookingEventRepository.save(BookingEvent.builder()
                .tenantId(booking.getTenantId())
                .bookingId(booking.getId())
                .eventType("PAYMENT_CANCELLED")
                .fromStatus(booking.getStatus().name())
                .toStatus(booking.getStatus().name())
                .actorType(actorType)
                .actorUserId(actorUserId)
                .detail(detail)
                .createdAt(now)
                .build());

        return new PaymentActionResponse(
                PaymentResponse.from(saved, booking.getCode(), false),
                buildOverview(booking, tenantId),
                false
        );
    }

    @Transactional
    public PaymentActionResponse collectCounterPayment(
            UUID tenantId,
            UUID actorUserId,
            BookingActorType actorType,
            UUID bookingId,
            CollectPaymentRequest request
    ) {
        requireTenantId(tenantId);
        if (request.method() != PaymentMethod.CASH && request.method() != PaymentMethod.VIETQR) {
            throw new AppException(
                    ErrorCode.INVALID_PAYMENT_METHOD,
                    "Thu tiền trực tiếp tại quầy chỉ hỗ trợ Tiền mặt (CASH) hoặc Chuyển khoản (VIETQR)"
            );
        }
        if (request.kind() == PaymentKind.REFUND) {
            throw new AppException(
                    ErrorCode.INVALID_PAYMENT_METHOD,
                    "Hoàn tiền cần thực hiện qua API hoàn tiền riêng"
            );
        }

        Booking booking = bookingRepository.findByIdAndTenantIdForUpdate(bookingId, tenantId)
                .orElseThrow(() -> new AppException(ErrorCode.BOOKING_NOT_FOUND));

        if (booking.getStatus() == BookingStatus.CANCELLED
                || booking.getStatus() == BookingStatus.EXPIRED
                || booking.getStatus() == BookingStatus.NO_SHOW) {
            throw new AppException(
                    ErrorCode.INVALID_BOOKING_STATUS,
                    "Không thể thu tiền cho đơn đã hủy, hết hạn hoặc vắng mặt"
            );
        }

        String txnRef = trimToNull(request.providerTxnRef());
        if (txnRef != null) {
            Optional<Payment> existingByRef = paymentRepository
                    .findByMethodAndProviderTxnRefForUpdate(request.method(), txnRef);
            if (existingByRef.isPresent()) {
                Payment existing = existingByRef.get();
                if (existing.getTenantId().equals(tenantId)
                        && existing.getBookingId().equals(booking.getId())
                        && existing.getStatus() == PaymentStatus.SUCCEEDED
                        && existing.getKind() != PaymentKind.REFUND) {
                    return new PaymentActionResponse(
                            PaymentResponse.from(existing, booking.getCode(), false),
                            buildOverview(booking, tenantId),
                            true
                    );
                }
                throw new AppException(ErrorCode.DUPLICATE_PAYMENT_REFERENCE);
            }
        }

        BookingPaymentSummary beforeSummary = loadSummary(booking);
        long remaining = Math.max(0L, booking.getPriceTotal() - beforeSummary.netPaid());
        if (remaining <= 0) {
            throw new AppException(ErrorCode.INVALID_PAYMENT_AMOUNT, "Đơn đặt chỗ đã được thanh toán đủ");
        }

        long amount = resolveCollectAmount(booking, request, remaining);
        if (amount <= 0 || amount > remaining) {
            throw new AppException(
                    ErrorCode.INVALID_PAYMENT_AMOUNT,
                    String.format("Số tiền thu phải từ 1 đến %d VNĐ (số tiền còn phải thu)", remaining)
            );
        }

        Instant now = Instant.now(clock);
        String note = trimToNull(request.note());
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("provider", request.method() == PaymentMethod.CASH ? "CASH" : "MANUAL_TRANSFER");
        payload.put("bookingCode", booking.getCode());
        payload.put("confirmedAt", now.toString());
        if (actorUserId != null) {
            payload.put("confirmedBy", actorUserId.toString());
        }
        if (note != null) {
            payload.put("note", note);
        }

        Payment saved = paymentRepository.saveAndFlush(Payment.builder()
                .tenantId(booking.getTenantId())
                .bookingId(booking.getId())
                .kind(request.kind())
                .method(request.method())
                .amount(amount)
                .status(PaymentStatus.SUCCEEDED)
                .providerTxnRef(txnRef)
                .providerPayload(payload)
                .confirmedBy(actorUserId)
                .paidAt(now)
                .createdAt(now)
                .updatedAt(now)
                .build());

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("paymentId", saved.getId().toString());
        detail.put("kind", saved.getKind().name());
        detail.put("method", saved.getMethod().name());
        detail.put("amount", saved.getAmount());
        if (txnRef != null) {
            detail.put("providerTxnRef", txnRef);
        }
        if (note != null) {
            detail.put("note", note);
        }

        bookingEventRepository.save(BookingEvent.builder()
                .tenantId(booking.getTenantId())
                .bookingId(booking.getId())
                .eventType("PAYMENT_COLLECTED")
                .fromStatus(booking.getStatus().name())
                .toStatus(booking.getStatus().name())
                .actorType(actorType)
                .actorUserId(actorUserId)
                .detail(detail)
                .createdAt(now)
                .build());

        BookingPaymentSummary afterSummary = loadSummary(booking);
        autoConfirmHeldBookingIfPaid(booking, saved, afterSummary.netPaid(), actorType, actorUserId, "COUNTER_COLLECT", now);

        Map<String, Object> auditDetail = new LinkedHashMap<>();
        auditDetail.put("bookingId", booking.getId().toString());
        auditDetail.put("bookingCode", booking.getCode());
        auditDetail.put("kind", saved.getKind().name());
        auditDetail.put("method", saved.getMethod().name());
        auditDetail.put("amount", saved.getAmount());
        if (note != null) {
            auditDetail.put("note", note);
        }
        auditLogService.record(tenantId, actorUserId, actorType.name(), "PAYMENT_COLLECTED_COUNTER", "PAYMENT", saved.getId().toString(), auditDetail);

        return new PaymentActionResponse(
                PaymentResponse.from(saved, booking.getCode(), false),
                buildOverview(booking, tenantId),
                false
        );
    }

    @Transactional
    public PaymentActionResponse refundBookingPayment(
            UUID tenantId,
            UUID actorUserId,
            BookingActorType actorType,
            UUID bookingId,
            RefundPaymentRequest request
    ) {
        requireTenantId(tenantId);
        Booking booking = bookingRepository.findByIdAndTenantIdForUpdate(bookingId, tenantId)
                .orElseThrow(() -> new AppException(ErrorCode.BOOKING_NOT_FOUND));

        String txnRef = trimToNull(request.providerTxnRef());
        if (txnRef != null) {
            Optional<Payment> existingByRef = paymentRepository
                    .findByMethodAndProviderTxnRefForUpdate(request.method(), txnRef);
            if (existingByRef.isPresent()) {
                Payment existing = existingByRef.get();
                if (existing.getTenantId().equals(tenantId)
                        && existing.getBookingId().equals(booking.getId())
                        && existing.getKind() == PaymentKind.REFUND
                        && existing.getStatus() == PaymentStatus.SUCCEEDED) {
                    return new PaymentActionResponse(
                            PaymentResponse.from(existing, booking.getCode(), false),
                            buildOverview(booking, tenantId),
                            true
                    );
                }
                throw new AppException(ErrorCode.DUPLICATE_PAYMENT_REFERENCE);
            }
        }

        BookingPaymentSummary beforeSummary = loadSummary(booking);
        long maxRefundable = beforeSummary.netPaid();
        if (maxRefundable <= 0) {
            throw new AppException(ErrorCode.INVALID_PAYMENT_AMOUNT, "Đơn đặt chỗ chưa có số dư thực thu để hoàn tiền");
        }
        if (request.amount() == null || request.amount() <= 0 || request.amount() > maxRefundable) {
            throw new AppException(
                    ErrorCode.INVALID_PAYMENT_AMOUNT,
                    String.format("Số tiền hoàn vượt quá tổng số tiền thực thu hiện tại (%d VNĐ)", maxRefundable)
            );
        }

        Instant now = Instant.now(clock);
        String reason = trimToNull(request.reason());
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("provider", "MANUAL_REFUND");
        payload.put("bookingCode", booking.getCode());
        payload.put("refundedAt", now.toString());
        if (actorUserId != null) {
            payload.put("refundedBy", actorUserId.toString());
        }
        if (reason != null) {
            payload.put("reason", reason);
        }

        Payment refund = paymentRepository.saveAndFlush(Payment.builder()
                .tenantId(booking.getTenantId())
                .bookingId(booking.getId())
                .kind(PaymentKind.REFUND)
                .method(request.method())
                .amount(request.amount())
                .status(PaymentStatus.SUCCEEDED)
                .providerTxnRef(txnRef)
                .providerPayload(payload)
                .confirmedBy(actorUserId)
                .paidAt(now)
                .createdAt(now)
                .updatedAt(now)
                .build());

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("paymentId", refund.getId().toString());
        detail.put("method", refund.getMethod().name());
        detail.put("amount", refund.getAmount());
        if (reason != null) {
            detail.put("reason", reason);
        }

        bookingEventRepository.save(BookingEvent.builder()
                .tenantId(booking.getTenantId())
                .bookingId(booking.getId())
                .eventType("PAYMENT_REFUNDED")
                .fromStatus(booking.getStatus().name())
                .toStatus(booking.getStatus().name())
                .actorType(actorType)
                .actorUserId(actorUserId)
                .detail(detail)
                .createdAt(now)
                .build());

        Map<String, Object> auditDetail = new LinkedHashMap<>();
        auditDetail.put("bookingId", booking.getId().toString());
        auditDetail.put("bookingCode", booking.getCode());
        auditDetail.put("method", refund.getMethod().name());
        auditDetail.put("amount", refund.getAmount());
        if (reason != null) {
            auditDetail.put("reason", reason);
        }
        auditLogService.record(tenantId, actorUserId, actorType.name(), "PAYMENT_REFUNDED", "PAYMENT", refund.getId().toString(), auditDetail);

        return new PaymentActionResponse(
                PaymentResponse.from(refund, booking.getCode(), false),
                buildOverview(booking, tenantId),
                false
        );
    }

    @Transactional
    public WebhookReconcileResponse reconcilePayOsWebhook(PayOsWebhookRequest request) {
        if (payOsProperties.checksumKey() == null || payOsProperties.checksumKey().isBlank()) {
            throw new AppException(ErrorCode.PAYMENT_METHOD_NOT_CONFIGURED, "Chưa cấu hình checksum key cho webhook payOS");
        }
        if (request == null || request.data() == null || request.data().isEmpty()
                || request.signature() == null || request.signature().isBlank()) {
            throw new AppException(ErrorCode.INVALID_WEBHOOK_SIGNATURE);
        }

        String expectedSig = PayOsSignatureUtils.signSortedData(request.data(), payOsProperties.checksumKey().trim());
        if (!PayOsSignatureUtils.verifySignature(expectedSig, request.signature())) {
            log.warn("Rejected payOS webhook with invalid signature");
            throw new AppException(ErrorCode.INVALID_WEBHOOK_SIGNATURE);
        }

        Long orderCode = parseLong(request.data().get("orderCode"));
        if (orderCode == null) {
            throw new AppException(ErrorCode.VALIDATION_ERROR, "Thiếu orderCode trong webhook payOS");
        }

        // payOS dashboard sends orderCode=123 test ping when saving Webhook URL
        if (orderCode == PAYOS_TEST_PING_ORDER_CODE) {
            return new WebhookReconcileResponse(
                    true, false, true, "PAYOS", String.valueOf(orderCode),
                    null, null, null, null, null
            );
        }

        String txnRef = String.valueOf(orderCode);
        Payment payment = paymentRepository
                .findByMethodAndProviderTxnRefForUpdate(PaymentMethod.VIETQR, txnRef)
                .orElseThrow(() -> new AppException(ErrorCode.PAYMENT_NOT_FOUND));

        boolean isSuccess = "00".equals(request.code())
                && !Boolean.FALSE.equals(request.success())
                && ("00".equals(stringOrNull(request.data().get("code"))) || request.data().get("code") == null);

        Long webhookAmount = parseLong(request.data().get("amount"));
        if (isSuccess && (webhookAmount == null || webhookAmount < payment.getAmount())) {
            log.warn("payOS webhook amount mismatch for orderCode={}: expected={}, actual={}",
                    txnRef, payment.getAmount(), webhookAmount);
            throw new AppException(
                    ErrorCode.INVALID_PAYMENT_AMOUNT,
                    "Số tiền trong webhook nhỏ hơn số tiền giao dịch yêu cầu"
            );
        }

        Booking booking = bookingRepository.findByIdForUpdate(payment.getBookingId())
                .orElseThrow(() -> new AppException(ErrorCode.BOOKING_NOT_FOUND));

        // Strict idempotency: already SUCCEEDED -> no duplicate payment/event/email
        if (payment.getStatus() == PaymentStatus.SUCCEEDED) {
            BookingPaymentSummary summary = loadSummary(booking);
            return new WebhookReconcileResponse(
                    true, true, false, "PAYOS", txnRef,
                    payment.getId(), booking.getId(), booking.getStatus(),
                    summary.netPaid(), summary.paymentStatus()
            );
        }

        Instant now = Instant.now(clock);
        if (!isSuccess) {
            if (payment.getStatus() != PaymentStatus.PENDING) {
                BookingPaymentSummary summary = loadSummary(booking);
                return new WebhookReconcileResponse(
                        true, true, false, "PAYOS", txnRef,
                        payment.getId(), booking.getId(), booking.getStatus(),
                        summary.netPaid(), summary.paymentStatus()
                );
            }
            Map<String, Object> payload = mutablePayload(payment.getProviderPayload());
            payload.put("webhookCode", request.code());
            payload.put("webhookDesc", request.desc());
            payload.put("webhookReceivedAt", now.toString());
            payment.setStatus(PaymentStatus.FAILED);
            payment.setProviderPayload(payload);
            paymentRepository.saveAndFlush(payment);

            bookingEventRepository.save(BookingEvent.builder()
                    .tenantId(booking.getTenantId())
                    .bookingId(booking.getId())
                    .eventType("PAYMENT_FAILED")
                    .fromStatus(booking.getStatus().name())
                    .toStatus(booking.getStatus().name())
                    .actorType(BookingActorType.SYSTEM)
                    .actorUserId(null)
                    .detail(Map.of(
                            "paymentId", payment.getId().toString(),
                            "provider", "PAYOS",
                            "code", String.valueOf(request.code())
                    ))
                    .createdAt(now)
                    .build());

            BookingPaymentSummary summary = loadSummary(booking);
            return new WebhookReconcileResponse(
                    true, false, false, "PAYOS", txnRef,
                    payment.getId(), booking.getId(), booking.getStatus(),
                    summary.netPaid(), summary.paymentStatus()
            );
        }

        Map<String, Object> payload = mutablePayload(payment.getProviderPayload());
        payload.put("webhookVerifiedAt", now.toString());
        payload.put("webhookCode", request.code());
        String bankRef = stringOrNull(request.data().get("reference"));
        if (bankRef != null) {
            payload.put("bankReference", bankRef);
        }
        String txTime = stringOrNull(request.data().get("transactionDateTime"));
        if (txTime != null) {
            payload.put("transactionDateTime", txTime);
        }

        payment.setStatus(PaymentStatus.SUCCEEDED);
        payment.setPaidAt(now);
        payment.setProviderPayload(payload);
        Payment savedPayment = paymentRepository.saveAndFlush(payment);

        Map<String, Object> eventDetail = new LinkedHashMap<>();
        eventDetail.put("paymentId", savedPayment.getId().toString());
        eventDetail.put("provider", "PAYOS");
        eventDetail.put("orderCode", txnRef);
        eventDetail.put("amount", savedPayment.getAmount());
        if (bankRef != null) {
            eventDetail.put("bankReference", bankRef);
        }

        bookingEventRepository.save(BookingEvent.builder()
                .tenantId(booking.getTenantId())
                .bookingId(booking.getId())
                .eventType("PAYMENT_WEBHOOK_RECONCILED")
                .fromStatus(booking.getStatus().name())
                .toStatus(booking.getStatus().name())
                .actorType(BookingActorType.SYSTEM)
                .actorUserId(null)
                .detail(eventDetail)
                .createdAt(now)
                .build());

        BookingPaymentSummary summary = loadSummary(booking);
        if (booking.getStatus() == BookingStatus.HELD) {
            autoConfirmHeldBookingIfPaid(booking, savedPayment, summary.netPaid(), BookingActorType.SYSTEM, null, "PAYOS_WEBHOOK", now);
        } else if (booking.getStatus() == BookingStatus.EXPIRED || booking.getStatus() == BookingStatus.CANCELLED) {
            bookingEventRepository.save(BookingEvent.builder()
                    .tenantId(booking.getTenantId())
                    .bookingId(booking.getId())
                    .eventType("PAYMENT_RECEIVED_AFTER_EXPIRY")
                    .fromStatus(booking.getStatus().name())
                    .toStatus(booking.getStatus().name())
                    .actorType(BookingActorType.SYSTEM)
                    .actorUserId(null)
                    .detail(Map.of(
                            "paymentId", savedPayment.getId().toString(),
                            "provider", "PAYOS",
                            "amount", savedPayment.getAmount(),
                            "note", "Tiền chuyển khoản đến sau khi đơn hết hạn/hủy, cần nhân viên đối soát hoàn tiền hoặc xếp lại lịch"
                    ))
                    .createdAt(now)
                    .build());
        }

        BookingPaymentSummary finalSummary = loadSummary(booking);
        return new WebhookReconcileResponse(
                true, false, false, "PAYOS", txnRef,
                savedPayment.getId(), booking.getId(), booking.getStatus(),
                finalSummary.netPaid(), finalSummary.paymentStatus()
        );
    }

    @Transactional
    public VnPayIpnResponse reconcileVnPayIpn(Map<String, String> params) {
        if (!vnPayProperties.isConfigured()) {
            return new VnPayIpnResponse("99", "VNPay gateway not configured");
        }
        if (!VnPayUrlBuilder.verifyIpnSignature(params, vnPayProperties.hashSecret())) {
            log.warn("Rejected VNPay IPN with invalid signature");
            return new VnPayIpnResponse("97", "Invalid Checksum");
        }

        String txnRef = trimToNull(params.get("vnp_TxnRef"));
        if (txnRef == null) {
            return new VnPayIpnResponse("01", "Order not Found");
        }

        Optional<Payment> paymentOpt = paymentRepository
                .findByMethodAndProviderTxnRefForUpdate(PaymentMethod.VNPAY, txnRef);
        if (paymentOpt.isEmpty()) {
            return new VnPayIpnResponse("01", "Order not Found");
        }
        Payment payment = paymentOpt.get();

        Long rawAmount = parseLong(params.get("vnp_Amount"));
        if (rawAmount == null || rawAmount != payment.getAmount() * 100L) {
            return new VnPayIpnResponse("04", "Invalid Amount");
        }

        if (payment.getStatus() == PaymentStatus.SUCCEEDED) {
            return new VnPayIpnResponse("02", "Order already confirmed");
        }
        if (payment.getStatus() != PaymentStatus.PENDING) {
            return new VnPayIpnResponse("02", "Order already processed");
        }

        Booking booking = bookingRepository.findByIdForUpdate(payment.getBookingId())
                .orElse(null);
        if (booking == null) {
            return new VnPayIpnResponse("01", "Order not Found");
        }

        Instant now = Instant.now(clock);
        boolean isSuccess = "00".equals(params.get("vnp_ResponseCode"))
                && "00".equals(params.get("vnp_TransactionStatus"));

        Map<String, Object> payload = mutablePayload(payment.getProviderPayload());
        payload.put("vnpResponseCode", params.get("vnp_ResponseCode"));
        payload.put("vnpTransactionStatus", params.get("vnp_TransactionStatus"));
        if (params.get("vnp_TransactionNo") != null) {
            payload.put("vnpTransactionNo", params.get("vnp_TransactionNo"));
        }
        payload.put("ipnVerifiedAt", now.toString());

        if (!isSuccess) {
            payment.setStatus(PaymentStatus.FAILED);
            payment.setProviderPayload(payload);
            paymentRepository.saveAndFlush(payment);
            bookingEventRepository.save(BookingEvent.builder()
                    .tenantId(booking.getTenantId())
                    .bookingId(booking.getId())
                    .eventType("PAYMENT_FAILED")
                    .fromStatus(booking.getStatus().name())
                    .toStatus(booking.getStatus().name())
                    .actorType(BookingActorType.SYSTEM)
                    .actorUserId(null)
                    .detail(Map.of("paymentId", payment.getId().toString(), "provider", "VNPAY"))
                    .createdAt(now)
                    .build());
            return new VnPayIpnResponse("00", "Confirm Success");
        }

        payment.setStatus(PaymentStatus.SUCCEEDED);
        payment.setPaidAt(now);
        payment.setProviderPayload(payload);
        Payment saved = paymentRepository.saveAndFlush(payment);

        bookingEventRepository.save(BookingEvent.builder()
                .tenantId(booking.getTenantId())
                .bookingId(booking.getId())
                .eventType("PAYMENT_WEBHOOK_RECONCILED")
                .fromStatus(booking.getStatus().name())
                .toStatus(booking.getStatus().name())
                .actorType(BookingActorType.SYSTEM)
                .actorUserId(null)
                .detail(Map.of(
                        "paymentId", saved.getId().toString(),
                        "provider", "VNPAY",
                        "txnRef", txnRef,
                        "amount", saved.getAmount()
                ))
                .createdAt(now)
                .build());

        BookingPaymentSummary summary = loadSummary(booking);
        if (booking.getStatus() == BookingStatus.HELD) {
            autoConfirmHeldBookingIfPaid(booking, saved, summary.netPaid(), BookingActorType.SYSTEM, null, "VNPAY_IPN", now);
        } else if (booking.getStatus() == BookingStatus.EXPIRED || booking.getStatus() == BookingStatus.CANCELLED) {
            bookingEventRepository.save(BookingEvent.builder()
                    .tenantId(booking.getTenantId())
                    .bookingId(booking.getId())
                    .eventType("PAYMENT_RECEIVED_AFTER_EXPIRY")
                    .fromStatus(booking.getStatus().name())
                    .toStatus(booking.getStatus().name())
                    .actorType(BookingActorType.SYSTEM)
                    .actorUserId(null)
                    .detail(Map.of(
                            "paymentId", saved.getId().toString(),
                            "provider", "VNPAY",
                            "amount", saved.getAmount(),
                            "note", "Tiền VNPay đến sau khi đơn hết hạn/hủy, cần nhân viên đối soát hoàn tiền hoặc xếp lại lịch"
                    ))
                    .createdAt(now)
                    .build());
        }

        return new VnPayIpnResponse("00", "Confirm Success");
    }

    private void autoConfirmHeldBookingIfPaid(
            Booking booking,
            Payment payment,
            long netPaid,
            BookingActorType actorType,
            UUID actorUserId,
            String via,
            Instant now
    ) {
        if (booking.getStatus() != BookingStatus.HELD) {
            return;
        }
        long requiredToConfirm = booking.getDepositRequired() > 0
                ? booking.getDepositRequired()
                : Math.min(1L, booking.getPriceTotal());
        if (netPaid < requiredToConfirm) {
            return;
        }

        // Guard booking_contact_chk constraint before flipping HELD -> CONFIRMED
        boolean hasContact = booking.getCustomerUserId() != null
                || (trimToNull(booking.getGuestName()) != null
                && (trimToNull(booking.getGuestPhone()) != null || trimToNull(booking.getGuestEmail()) != null));
        if (!hasContact) {
            throw new AppException(
                    ErrorCode.VALIDATION_ERROR,
                    "Đơn giữ chỗ thiếu thông tin liên hệ khách hàng nên chưa thể tự xác nhận"
            );
        }

        if (booking.getManageTokenHash() == null || booking.getManageTokenHash().isBlank()) {
            booking.setManageTokenHash(HashUtils.sha256Hex(HashUtils.generateSecureToken()));
        }
        // Keep holdTokenHash intact so customer's polling session can call /payment-status & /claim-ticket once
        booking.setStatus(BookingStatus.CONFIRMED);
        booking.setConfirmedAt(now);
        booking.setHoldExpiresAt(null);
        bookingRepository.saveAndFlush(booking);

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("code", booking.getCode());
        detail.put("via", via);
        detail.put("paymentId", payment.getId().toString());
        detail.put("netPaid", netPaid);
        detail.put("confirmedAt", now.toString());

        bookingEventRepository.save(BookingEvent.builder()
                .tenantId(booking.getTenantId())
                .bookingId(booking.getId())
                .eventType("BOOKING_CONFIRMED")
                .fromStatus(BookingStatus.HELD.name())
                .toStatus(BookingStatus.CONFIRMED.name())
                .actorType(actorType)
                .actorUserId(actorUserId)
                .detail(detail)
                .createdAt(now)
                .build());

        if (trimToNull(booking.getGuestEmail()) != null) {
            Venue venue = venueRepository.findById(booking.getVenueId()).orElse(null);
            Resource resource = resourceRepository.findById(booking.getResourceId()).orElse(null);
            Map<String, Object> mailPayload = new LinkedHashMap<>();
            mailPayload.put("bookingId", booking.getId().toString());
            mailPayload.put("code", booking.getCode());
            mailPayload.put("venueName", venue == null ? "" : venue.getName());
            mailPayload.put("resourceName", resource == null ? "" : resource.getName());
            mailPayload.put("startAt", booking.getStartAt().toString());
            mailPayload.put("endAt", booking.getEndAt().toString());
            mailPayload.put("priceTotal", booking.getPriceTotal());
            mailPayload.put("depositRequired", booking.getDepositRequired());
            mailPayload.put("netPaid", netPaid);

            emailOutboxRepository.save(EmailOutbox.builder()
                    .tenantId(booking.getTenantId())
                    .toEmail(booking.getGuestEmail().trim())
                    .template("BOOKING_CONFIRMED")
                    .subject(String.format(
                            "[ĐặtChỗ] Đã nhận thanh toán & xác nhận đơn %s",
                            booking.getCode()
                    ))
                    .payload(mailPayload)
                    .status(EmailStatus.PENDING)
                    .nextAttemptAt(now)
                    .createdAt(now)
                    .build());
        }
    }

    private BookingPaymentOverviewResponse buildOverview(Booking booking, UUID tenantId) {
        BookingPaymentSummary summary = loadSummary(booking);
        long remaining = Math.max(0L, booking.getPriceTotal() - summary.netPaid());
        List<PaymentResponse> payments = paymentRepository
                .findAllByBookingIdAndTenantIdOrderByCreatedAtDesc(booking.getId(), tenantId)
                .stream()
                .map(p -> PaymentResponse.from(p, booking.getCode(), false))
                .toList();

        return new BookingPaymentOverviewResponse(
                booking.getId(),
                booking.getCode(),
                booking.getStatus(),
                booking.getPriceTotal(),
                booking.getDepositRequired(),
                summary.netPaid(),
                remaining,
                summary.paymentStatus(),
                booking.getConfirmedAt(),
                payments
        );
    }

    private BookingPaymentSummary loadSummary(Booking booking) {
        return bookingPaymentSummaryRepository.findByBookingId(booking.getId())
                .orElseGet(() -> BookingPaymentSummary.defaultFor(booking.getId(), booking.getPriceTotal()));
    }

    private long resolveCollectAmount(Booking booking, CollectPaymentRequest request, long remaining) {
        if (request.amount() != null) {
            return request.amount();
        }
        return switch (request.kind()) {
            case DEPOSIT -> booking.getDepositRequired() > 0 ? Math.min(booking.getDepositRequired(), remaining) : remaining;
            case FULL, BALANCE -> remaining;
            case REFUND -> 0L;
        };
    }

    private void verifyHoldToken(Booking booking, String rawHoldToken) {
        if (rawHoldToken == null || rawHoldToken.isBlank() || booking.getHoldTokenHash() == null) {
            throw new AppException(ErrorCode.INVALID_HOLD_TOKEN);
        }
        String providedHash = HashUtils.sha256Hex(rawHoldToken.trim());
        boolean matched = MessageDigest.isEqual(
                booking.getHoldTokenHash().trim().getBytes(StandardCharsets.UTF_8),
                providedHash.getBytes(StandardCharsets.UTF_8)
        );
        if (!matched) {
            throw new AppException(ErrorCode.INVALID_HOLD_TOKEN);
        }
    }

    private static void requireTenantId(UUID tenantId) {
        if (tenantId == null) {
            throw new AppException(ErrorCode.FORBIDDEN, "Tài khoản chưa thuộc tổ chức/tenant nào");
        }
    }

    private static Map<String, Object> mutablePayload(Map<String, Object> existing) {
        return existing == null ? new LinkedHashMap<>() : new LinkedHashMap<>(existing);
    }

    private static Long parseLong(Object value) {
        if (value == null) return null;
        if (value instanceof Number n) return n.longValue();
        try {
            return Long.parseLong(value.toString().trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static String stringOrNull(Object value) {
        if (value == null) return null;
        String s = value.toString().trim();
        return s.isEmpty() ? null : s;
    }

    private static String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
