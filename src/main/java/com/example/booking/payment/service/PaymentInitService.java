package com.example.booking.payment.service;

import com.example.booking.auth.entity.AppUser;
import com.example.booking.auth.repository.AppUserRepository;
import com.example.booking.booking.entity.Booking;
import com.example.booking.booking.entity.BookingEvent;
import com.example.booking.booking.entity.enums.BookingActorType;
import com.example.booking.booking.entity.enums.BookingStatus;
import com.example.booking.booking.entity.enums.CancelledBy;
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
import com.example.booking.payment.util.VietQrPayloadBuilder;
import com.example.booking.payment.util.VietnamBankCatalog;
import com.example.booking.payment.util.VnPayUrlBuilder;
import com.example.booking.resource.entity.Resource;
import com.example.booking.resource.repository.ResourceRepository;
import com.example.booking.venue.dto.VenueBankAccountResponse;
import com.example.booking.venue.entity.Venue;
import com.example.booking.venue.repository.VenueRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Nghiệp vụ khởi tạo giao dịch thanh toán ({@code VIETQR}, {@code CASH}, {@code VNPAY})
 * cho phiên giữ chỗ công khai và cho quầy vận hành của chủ cơ sở / nhân viên.
 */
@Service
@RequiredArgsConstructor
public class PaymentInitService {

    private static final long PAYOS_MIN_AMOUNT_VND = 2_000L;
    private static final Duration MANAGE_QR_EXPIRY = Duration.ofMinutes(15);
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final BookingRepository bookingRepository;
    private final BookingEventRepository bookingEventRepository;
    private final VenueRepository venueRepository;
    private final ResourceRepository resourceRepository;
    private final AppUserRepository appUserRepository;
    private final PaymentRepository paymentRepository;
    private final CustomerFlagService customerFlagService;
    private final PayOsGatewayClient payOsGatewayClient;
    private final PayOsProperties payOsProperties;
    private final VnPayProperties vnPayProperties;
    private final Clock clock;

    @Transactional(noRollbackFor = AppException.class)
    public PaymentResponse initializePublicPayment(
            UUID bookingId,
            CreatePublicPaymentRequest request,
            UUID authenticatedUserId
    ) {
        Booking booking = bookingRepository.findByIdForUpdate(bookingId)
                .orElseThrow(() -> new AppException(ErrorCode.BOOKING_NOT_FOUND));

        Instant now = Instant.now(clock);
        validateActiveHoldForCustomer(booking, request.holdToken(), authenticatedUserId, now);

        Venue venue = venueRepository.findById(booking.getVenueId())
                .orElseThrow(() -> new AppException(ErrorCode.VENUE_NOT_FOUND));
        Resource resource = resourceRepository.findById(booking.getResourceId())
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND));

        applyAndValidateGuestContact(booking, resource, request, authenticatedUserId);

        CustomerFlagService.CustomerFlagEvaluation flagEval = customerFlagService.evaluateForTenant(
                booking.getTenantId(), booking.getGuestEmail(), booking.getGuestPhone()
        );
        if (flagEval.isBlocked()) {
            booking.setStatus(BookingStatus.CANCELLED);
            booking.setCancelledAt(now);
            booking.setCancelledBy(CancelledBy.SYSTEM);
            booking.setCancelReason("CUSTOMER_BLOCKED");
            booking.setHoldTokenHash(null);
            booking.setHoldExpiresAt(null);
            bookingRepository.saveAndFlush(booking);
            bookingEventRepository.save(BookingEvent.builder()
                    .tenantId(booking.getTenantId())
                    .bookingId(booking.getId())
                    .eventType("BOOKING_BLOCKED_CANCELLED")
                    .fromStatus(BookingStatus.HELD.name())
                    .toStatus(BookingStatus.CANCELLED.name())
                    .actorType(BookingActorType.SYSTEM)
                    .actorUserId(null)
                    .detail(Map.of("reason", "CUSTOMER_BLOCKED", "cancelledAt", now.toString()))
                    .createdAt(now)
                    .build());
            throw new AppException(ErrorCode.CUSTOMER_BLOCKED);
        }
        if (flagEval.requiresDeposit() && booking.getDepositRequired() == 0 && booking.getPriceTotal() > 0) {
            booking.setDepositRequired(flagEval.resolveEffectiveDeposit(booking.getPriceTotal(), 0L));
            bookingRepository.saveAndFlush(booking);
        }

        PaymentKind kind = request.kind() != null
                ? request.kind()
                : (booking.getDepositRequired() > 0 ? PaymentKind.DEPOSIT : PaymentKind.FULL);

        if (kind != PaymentKind.DEPOSIT && kind != PaymentKind.FULL) {
            throw new AppException(
                    ErrorCode.INVALID_PAYMENT_METHOD,
                    "Khách đặt online chỉ có thể khởi tạo giao dịch đặt cọc (DEPOSIT) hoặc toàn bộ (FULL)"
            );
        }

        long amount = kind == PaymentKind.DEPOSIT ? booking.getDepositRequired() : booking.getPriceTotal();
        if (amount <= 0) {
            throw new AppException(
                    ErrorCode.INVALID_PAYMENT_AMOUNT,
                    kind == PaymentKind.DEPOSIT
                            ? "Đơn đặt chỗ này không yêu cầu đặt cọc"
                            : "Đơn đặt chỗ miễn phí không cần tạo giao dịch thanh toán"
            );
        }

        if (request.method() == PaymentMethod.CASH && kind == PaymentKind.DEPOSIT && booking.getDepositRequired() > 0) {
            throw new AppException(
                    ErrorCode.INVALID_PAYMENT_METHOD,
                    "Đơn yêu cầu đặt cọc online không thể chọn thanh toán tiền mặt trước"
            );
        }

        Optional<Payment> existingPending = paymentRepository
                .findFirstByBookingIdAndKindAndMethodAndStatusOrderByCreatedAtDesc(
                        booking.getId(), kind, request.method(), PaymentStatus.PENDING
                );
        if (existingPending.isPresent() && existingPending.get().getAmount() == amount) {
            return PaymentResponse.from(existingPending.get(), booking.getCode(), true);
        }

        return createAndSavePayment(
                booking,
                venue,
                resource,
                kind,
                request.method(),
                amount,
                booking.getHoldExpiresAt(),
                BookingActorType.CUSTOMER,
                booking.getCustomerUserId(),
                null,
                now
        );
    }

    @Transactional(readOnly = true)
    public List<PaymentResponse> listPublicBookingPayments(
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
            throw new AppException(ErrorCode.FORBIDDEN, "Bạn không có quyền xem thanh toán của phiên giữ chỗ này");
        }

        return paymentRepository.findAllByBookingIdOrderByCreatedAtDesc(booking.getId())
                .stream()
                .map(p -> PaymentResponse.from(p, booking.getCode(), false))
                .toList();
    }

    @Transactional
    public PaymentResponse initializeManagePayment(
            UUID tenantId,
            UUID actorUserId,
            BookingActorType actorType,
            UUID bookingId,
            CreateManagePaymentRequest request
    ) {
        if (tenantId == null) {
            throw new AppException(ErrorCode.FORBIDDEN, "Tài khoản chưa thuộc tổ chức/tenant nào");
        }
        if (request.kind() == PaymentKind.REFUND) {
            throw new AppException(
                    ErrorCode.INVALID_PAYMENT_METHOD,
                    "Hoàn tiền cần thực hiện qua API hoàn tiền chuyên biệt"
            );
        }

        Booking booking = bookingRepository.findByIdAndTenantIdForUpdate(bookingId, tenantId)
                .orElseThrow(() -> new AppException(ErrorCode.BOOKING_NOT_FOUND));

        if (booking.getStatus() == BookingStatus.CANCELLED
                || booking.getStatus() == BookingStatus.EXPIRED
                || booking.getStatus() == BookingStatus.NO_SHOW) {
            throw new AppException(
                    ErrorCode.INVALID_BOOKING_STATUS,
                    "Không thể khởi tạo thanh toán cho đơn đã hủy, hết hạn hoặc vắng mặt"
            );
        }

        Venue venue = venueRepository.findById(booking.getVenueId())
                .orElseThrow(() -> new AppException(ErrorCode.VENUE_NOT_FOUND));
        Resource resource = resourceRepository.findById(booking.getResourceId())
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND));

        Instant now = Instant.now(clock);
        long amount = resolveManagePaymentAmount(booking, request);

        Optional<Payment> existingPending = paymentRepository
                .findFirstByBookingIdAndKindAndMethodAndStatusOrderByCreatedAtDesc(
                        booking.getId(), request.kind(), request.method(), PaymentStatus.PENDING
                );
        if (existingPending.isPresent() && existingPending.get().getAmount() == amount) {
            return PaymentResponse.from(existingPending.get(), booking.getCode(), true);
        }

        Instant expiresAt = booking.getStatus() == BookingStatus.HELD && booking.getHoldExpiresAt() != null
                ? booking.getHoldExpiresAt()
                : now.plus(MANAGE_QR_EXPIRY);

        return createAndSavePayment(
                booking,
                venue,
                resource,
                request.kind(),
                request.method(),
                amount,
                expiresAt,
                actorType,
                actorUserId,
                trimToNull(request.note()),
                now
        );
    }

    @Transactional(readOnly = true)
    public List<PaymentResponse> listManageBookingPayments(UUID tenantId, UUID bookingId) {
        if (tenantId == null) {
            throw new AppException(ErrorCode.FORBIDDEN, "Tài khoản chưa thuộc tổ chức/tenant nào");
        }
        Booking booking = bookingRepository.findByIdAndTenantId(bookingId, tenantId)
                .orElseThrow(() -> new AppException(ErrorCode.BOOKING_NOT_FOUND));

        return paymentRepository.findAllByBookingIdAndTenantIdOrderByCreatedAtDesc(booking.getId(), tenantId)
                .stream()
                .map(p -> PaymentResponse.from(p, booking.getCode(), false))
                .toList();
    }

    private PaymentResponse createAndSavePayment(
            Booking booking,
            Venue venue,
            Resource resource,
            PaymentKind kind,
            PaymentMethod method,
            long amount,
            Instant expiresAt,
            BookingActorType actorType,
            UUID actorUserId,
            String note,
            Instant now
    ) {
        String transferContent = VietQrPayloadBuilder.buildTransferContent(booking.getCode());
        String providerTxnRef;
        Map<String, Object> providerPayload = new LinkedHashMap<>();
        providerPayload.put("bookingCode", booking.getCode());
        providerPayload.put("transferContent", transferContent);
        if (expiresAt != null) {
            providerPayload.put("expiresAt", expiresAt.toString());
        }
        if (note != null) {
            providerPayload.put("note", note);
        }

        switch (method) {
            case VIETQR -> providerTxnRef = populateVietQrPayload(
                    booking, venue, resource, amount, transferContent, expiresAt, providerPayload, now
            );
            case VNPAY -> providerTxnRef = populateVnPayPayload(
                    booking, amount, transferContent, expiresAt, providerPayload, now
            );
            case CASH -> {
                providerTxnRef = null;
                providerPayload.put("provider", "CASH");
            }
            default -> throw new AppException(ErrorCode.INVALID_PAYMENT_METHOD);
        }

        Payment saved = paymentRepository.save(Payment.builder()
                .tenantId(booking.getTenantId())
                .bookingId(booking.getId())
                .kind(kind)
                .method(method)
                .amount(amount)
                .status(PaymentStatus.PENDING)
                .providerTxnRef(providerTxnRef)
                .providerPayload(providerPayload)
                .createdAt(now)
                .updatedAt(now)
                .build());

        Map<String, Object> eventDetail = new LinkedHashMap<>();
        eventDetail.put("paymentId", saved.getId().toString());
        eventDetail.put("kind", kind.name());
        eventDetail.put("method", method.name());
        eventDetail.put("amount", amount);
        eventDetail.put("provider", providerPayload.get("provider"));
        if (providerTxnRef != null) {
            eventDetail.put("providerTxnRef", providerTxnRef);
        }

        bookingEventRepository.save(BookingEvent.builder()
                .tenantId(booking.getTenantId())
                .bookingId(booking.getId())
                .eventType("PAYMENT_INITIALIZED")
                .fromStatus(booking.getStatus().name())
                .toStatus(booking.getStatus().name())
                .actorType(actorType)
                .actorUserId(actorUserId)
                .detail(eventDetail)
                .createdAt(now)
                .build());

        return PaymentResponse.from(saved, booking.getCode(), false);
    }

    private String populateVietQrPayload(
            Booking booking,
            Venue venue,
            Resource resource,
            long amount,
            String transferContent,
            Instant expiresAt,
            Map<String, Object> payload,
            Instant now
    ) {
        if (payOsProperties.isConfigured()) {
            if (amount < PAYOS_MIN_AMOUNT_VND) {
                throw new AppException(
                        ErrorCode.INVALID_PAYMENT_AMOUNT,
                        "Cổng thanh toán payOS yêu cầu số tiền tối thiểu 2.000 VNĐ"
                );
            }
            long orderCode = generateUniquePayOsOrderCode(now);
            String returnUrl = appendQueryParam(payOsProperties.resolvedReturnUrl(), "code", booking.getCode());
            String cancelUrl = appendQueryParam(payOsProperties.resolvedCancelUrl(), "code", booking.getCode());

            PayOsGatewayClient.PayOsPaymentLinkResult result = payOsGatewayClient.createPaymentLink(
                    new PayOsGatewayClient.PayOsCreateLinkCommand(
                            orderCode,
                            amount,
                            transferContent,
                            booking.getGuestName(),
                            booking.getGuestEmail(),
                            booking.getGuestPhone(),
                            "Dat cho " + resource.getName(),
                            expiresAt,
                            returnUrl,
                            cancelUrl
                    )
            );

            payload.put("provider", "PAYOS");
            payload.put("orderCode", result.orderCode());
            payload.put("paymentLinkId", result.paymentLinkId());
            payload.put("checkoutUrl", result.checkoutUrl());
            payload.put("qrCode", result.qrCode());
            if (result.bin() != null) {
                payload.put("bankBin", result.bin());
                String shortName = VietnamBankCatalog.resolveShortName(result.bin());
                if (shortName != null) {
                    payload.put("bankShortName", shortName);
                }
            }
            if (result.accountNumber() != null) {
                payload.put("bankAccountNo", result.accountNumber());
            }
            if (result.accountName() != null) {
                payload.put("bankAccountName", result.accountName());
            }
            return String.valueOf(result.orderCode());
        }

        if (!VenueBankAccountResponse.isBankConfigured(venue)) {
            throw new AppException(ErrorCode.VENUE_BANK_NOT_CONFIGURED);
        }

        String qrCode = VietQrPayloadBuilder.buildDynamicQr(
                venue.getBankBin(),
                venue.getBankAccountNo(),
                amount,
                transferContent
        );
        String qrImageUrl = VietQrPayloadBuilder.buildQuickLinkImageUrl(
                venue.getBankBin(),
                venue.getBankAccountNo(),
                amount,
                transferContent,
                venue.getBankAccountName()
        );
        String txnRef = generateUniquePrefixedRef(PaymentMethod.VIETQR, "VQR-" + booking.getCode());

        payload.put("provider", "DIRECT_VIETQR");
        payload.put("qrCode", qrCode);
        payload.put("qrImageUrl", qrImageUrl);
        payload.put("bankBin", venue.getBankBin());
        String shortName = VietnamBankCatalog.resolveShortName(venue.getBankBin());
        if (shortName != null) {
            payload.put("bankShortName", shortName);
        }
        payload.put("bankAccountNo", venue.getBankAccountNo());
        payload.put("bankAccountName", venue.getBankAccountName());
        return txnRef;
    }

    private String populateVnPayPayload(
            Booking booking,
            long amount,
            String transferContent,
            Instant expiresAt,
            Map<String, Object> payload,
            Instant now
    ) {
        if (!vnPayProperties.isConfigured()) {
            throw new AppException(ErrorCode.PAYMENT_METHOD_NOT_CONFIGURED, "Cổng thanh toán VNPay chưa được cấu hình");
        }
        String txnRef = generateUniquePrefixedRef(PaymentMethod.VNPAY, "VNP-" + booking.getCode());
        String checkoutUrl = VnPayUrlBuilder.buildPaymentUrl(
                new VnPayUrlBuilder.VnPayCreateCommand(
                        txnRef,
                        amount,
                        transferContent,
                        now,
                        expiresAt,
                        "127.0.0.1"
                ),
                vnPayProperties
        );
        payload.put("provider", "VNPAY");
        payload.put("checkoutUrl", checkoutUrl);
        return txnRef;
    }

    private void validateActiveHoldForCustomer(
            Booking booking,
            String rawHoldToken,
            UUID authenticatedUserId,
            Instant now
    ) {
        if (booking.getStatus() == BookingStatus.CONFIRMED) {
            throw new AppException(ErrorCode.BOOKING_ALREADY_CONFIRMED);
        }
        if (booking.getStatus() == BookingStatus.EXPIRED) {
            throw new AppException(ErrorCode.HOLD_EXPIRED);
        }
        if (booking.getStatus() != BookingStatus.HELD) {
            throw new AppException(ErrorCode.INVALID_BOOKING_STATUS);
        }

        verifyHoldToken(booking, rawHoldToken);

        if (booking.getHoldExpiresAt() == null || !booking.getHoldExpiresAt().isAfter(now)) {
            markHoldExpired(booking, now);
            throw new AppException(ErrorCode.HOLD_EXPIRED);
        }

        if (booking.getCustomerUserId() != null
                && authenticatedUserId != null
                && !booking.getCustomerUserId().equals(authenticatedUserId)) {
            throw new AppException(ErrorCode.FORBIDDEN, "Bạn không có quyền thanh toán phiên giữ chỗ này");
        }
    }

    private void applyAndValidateGuestContact(
            Booking booking,
            Resource resource,
            CreatePublicPaymentRequest request,
            UUID authenticatedUserId
    ) {
        UUID effectiveCustomerId = booking.getCustomerUserId() != null
                ? booking.getCustomerUserId()
                : authenticatedUserId;

        Short effectiveParticipants = request.participants() != null
                ? request.participants()
                : booking.getParticipants();
        if (effectiveParticipants != null
                && resource.getCapacity() != null
                && effectiveParticipants > resource.getCapacity()) {
            throw new AppException(
                    ErrorCode.VALIDATION_ERROR,
                    String.format(
                            "Số người tham gia (%d) vượt quá sức chứa tối đa (%d người)",
                            effectiveParticipants, resource.getCapacity()
                    )
            );
        }

        String effectiveName = firstNonBlank(request.guestName(), booking.getGuestName());
        String effectivePhone = firstNonBlank(request.guestPhone(), booking.getGuestPhone());
        String effectiveEmail = normalizeEmailOrNull(firstNonBlank(request.guestEmail(), booking.getGuestEmail()));

        if (effectiveCustomerId != null) {
            AppUser user = appUserRepository.findById(effectiveCustomerId).orElse(null);
            if (user != null) {
                if (effectiveName == null) effectiveName = trimToNull(user.getFullName());
                if (effectivePhone == null) effectivePhone = trimToNull(user.getPhone());
                if (effectiveEmail == null) effectiveEmail = normalizeEmailOrNull(user.getEmail());
            }
        } else {
            if (effectiveName == null) {
                throw new AppException(ErrorCode.VALIDATION_ERROR, "Vui lòng nhập họ tên khách đặt chỗ trước khi thanh toán");
            }
            if (effectivePhone == null && effectiveEmail == null) {
                throw new AppException(
                        ErrorCode.VALIDATION_ERROR,
                        "Vui lòng nhập ít nhất số điện thoại hoặc email liên hệ trước khi thanh toán"
                );
            }
        }

        booking.setCustomerUserId(effectiveCustomerId);
        booking.setGuestName(effectiveName);
        booking.setGuestPhone(effectivePhone);
        booking.setGuestEmail(effectiveEmail);
        booking.setParticipants(effectiveParticipants);
        if (trimToNull(request.purpose()) != null) {
            booking.setPurpose(trimToNull(request.purpose()));
        }
        if (trimToNull(request.note()) != null) {
            booking.setNote(trimToNull(request.note()));
        }
    }

    private long resolveManagePaymentAmount(Booking booking, CreateManagePaymentRequest request) {
        return switch (request.kind()) {
            case DEPOSIT -> {
                long deposit = booking.getDepositRequired();
                if (deposit <= 0) {
                    throw new AppException(ErrorCode.INVALID_PAYMENT_AMOUNT, "Đơn đặt chỗ này không có tiền cọc yêu cầu");
                }
                yield deposit;
            }
            case FULL -> {
                long total = booking.getPriceTotal();
                if (total <= 0) {
                    throw new AppException(ErrorCode.INVALID_PAYMENT_AMOUNT, "Đơn đặt chỗ miễn phí không cần thanh toán");
                }
                yield total;
            }
            case BALANCE -> {
                long netPaid = paymentRepository.sumNetPaidByBookingId(booking.getId());
                long remaining = Math.max(0L, booking.getPriceTotal() - netPaid);
                if (remaining <= 0) {
                    throw new AppException(ErrorCode.INVALID_PAYMENT_AMOUNT, "Đơn đặt chỗ đã được thanh toán đủ");
                }
                if (request.amount() != null) {
                    if (request.amount() <= 0 || request.amount() > remaining) {
                        throw new AppException(
                                ErrorCode.INVALID_PAYMENT_AMOUNT,
                                String.format("Số tiền thu thêm phải từ 1 đến %d VNĐ (phần còn lại)", remaining)
                        );
                    }
                    yield request.amount();
                }
                yield remaining;
            }
            case REFUND -> throw new AppException(ErrorCode.INVALID_PAYMENT_METHOD);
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

    private void markHoldExpired(Booking booking, Instant now) {
        booking.setStatus(BookingStatus.EXPIRED);
        bookingRepository.saveAndFlush(booking);

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("reason", "HOLD_EXPIRED_ON_PAYMENT_INIT");
        if (booking.getHoldExpiresAt() != null) {
            detail.put("holdExpiresAt", booking.getHoldExpiresAt().toString());
        }
        detail.put("expiredAt", now.toString());

        bookingEventRepository.save(BookingEvent.builder()
                .tenantId(booking.getTenantId())
                .bookingId(booking.getId())
                .eventType("BOOKING_EXPIRED")
                .fromStatus(BookingStatus.HELD.name())
                .toStatus(BookingStatus.EXPIRED.name())
                .actorType(BookingActorType.SYSTEM)
                .actorUserId(null)
                .detail(detail)
                .createdAt(now)
                .build());
    }

    private long generateUniquePayOsOrderCode(Instant now) {
        for (int attempt = 0; attempt < 10; attempt++) {
            long candidate = now.getEpochSecond() * 100_000L + (10_000 + SECURE_RANDOM.nextInt(90_000));
            if (!paymentRepository.existsByMethodAndProviderTxnRef(PaymentMethod.VIETQR, String.valueOf(candidate))) {
                return candidate;
            }
        }
        throw new AppException(ErrorCode.INTERNAL_ERROR, "Không thể sinh mã đơn thanh toán duy nhất");
    }

    private String generateUniquePrefixedRef(PaymentMethod method, String prefix) {
        for (int attempt = 0; attempt < 10; attempt++) {
            int suffix = 1000 + SECURE_RANDOM.nextInt(9000);
            String candidate = prefix + "-" + suffix;
            if (!paymentRepository.existsByMethodAndProviderTxnRef(method, candidate)) {
                return candidate;
            }
        }
        throw new AppException(ErrorCode.INTERNAL_ERROR, "Không thể sinh mã tham chiếu thanh toán duy nhất");
    }

    private static String appendQueryParam(String baseUrl, String key, String value) {
        String separator = baseUrl.contains("?") ? "&" : "?";
        return baseUrl + separator + key + "=" + URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static String firstNonBlank(String primary, String fallback) {
        String first = trimToNull(primary);
        return first != null ? first : trimToNull(fallback);
    }

    private static String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String normalizeEmailOrNull(String email) {
        String trimmed = trimToNull(email);
        return trimmed == null ? null : trimmed.toLowerCase(Locale.ROOT);
    }
}
