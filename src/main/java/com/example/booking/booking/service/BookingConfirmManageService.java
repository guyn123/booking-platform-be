package com.example.booking.booking.service;

import com.example.booking.auth.entity.AppUser;
import com.example.booking.auth.repository.AppUserRepository;
import com.example.booking.booking.dto.BookingConfirmResponse;
import com.example.booking.booking.dto.CancelPublicBookingRequest;
import com.example.booking.booking.dto.ConfirmBookingRequest;
import com.example.booking.booking.dto.PublicBookingDetailResponse;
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
import com.example.booking.notification.entity.EmailOutbox;
import com.example.booking.notification.entity.enums.EmailStatus;
import com.example.booking.notification.repository.EmailOutboxRepository;
import com.example.booking.payment.dto.BookingPaymentSummary;
import com.example.booking.payment.repository.BookingPaymentSummaryRepository;
import com.example.booking.policy.entity.BookingPolicy;
import com.example.booking.policy.repository.BookingPolicyRepository;
import com.example.booking.resource.entity.Resource;
import com.example.booking.resource.entity.ResourceType;
import com.example.booking.resource.repository.ResourceRepository;
import com.example.booking.resource.repository.ResourceTypeRepository;
import com.example.booking.venue.entity.Venue;
import com.example.booking.venue.repository.VenueRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;

/**
 * Nghiệp vụ xác nhận phiên giữ chỗ ({@code HELD -> CONFIRMED}), nhả giữ chỗ sớm,
 * và tự tra cứu / tự hủy đơn bằng {@code manage_token} (không yêu cầu đăng nhập).
 */
@Service
@RequiredArgsConstructor
public class BookingConfirmManageService {

    private final BookingRepository bookingRepository;
    private final BookingEventRepository bookingEventRepository;
    private final VenueRepository venueRepository;
    private final ResourceRepository resourceRepository;
    private final ResourceTypeRepository resourceTypeRepository;
    private final BookingPolicyRepository bookingPolicyRepository;
    private final AppUserRepository appUserRepository;
    private final EmailOutboxRepository emailOutboxRepository;
    private final BookingPaymentSummaryRepository bookingPaymentSummaryRepository;
    private final CustomerFlagService customerFlagService;
    private final Clock clock;

    @Transactional(noRollbackFor = AppException.class)
    public BookingConfirmResponse confirmBooking(
            UUID bookingId,
            ConfirmBookingRequest request,
            UUID authenticatedUserId
    ) {
        Booking booking = bookingRepository.findByIdForUpdate(bookingId)
                .orElseThrow(() -> new AppException(ErrorCode.BOOKING_NOT_FOUND));

        Instant now = Instant.now(clock);

        if (booking.getStatus() == BookingStatus.CONFIRMED) {
            throw new AppException(ErrorCode.BOOKING_ALREADY_CONFIRMED);
        }
        if (booking.getStatus() == BookingStatus.EXPIRED) {
            throw new AppException(ErrorCode.HOLD_EXPIRED);
        }
        if (booking.getStatus() != BookingStatus.HELD) {
            throw new AppException(ErrorCode.INVALID_BOOKING_STATUS);
        }

        verifyHoldToken(booking, request.holdToken());

        if (booking.getHoldExpiresAt() == null || !booking.getHoldExpiresAt().isAfter(now)) {
            markHoldExpired(booking, now);
            throw new AppException(ErrorCode.HOLD_EXPIRED);
        }

        if (booking.getCustomerUserId() != null
                && authenticatedUserId != null
                && !booking.getCustomerUserId().equals(authenticatedUserId)) {
            throw new AppException(ErrorCode.FORBIDDEN, "Bạn không có quyền xác nhận phiên giữ chỗ này");
        }

        BookingContext ctx = loadBookingContext(booking);

        boolean requireLogin = ctx.policy() != null && ctx.policy().isRequireLogin();
        UUID effectiveCustomerId = booking.getCustomerUserId() != null
                ? booking.getCustomerUserId()
                : authenticatedUserId;

        if (requireLogin && effectiveCustomerId == null) {
            throw new AppException(ErrorCode.UNAUTHORIZED, "Cơ sở yêu cầu đăng nhập tài khoản để xác nhận đặt chỗ");
        }

        Short effectiveParticipants = request.participants() != null
                ? request.participants()
                : booking.getParticipants();
        if (effectiveParticipants != null
                && ctx.resource().getCapacity() != null
                && effectiveParticipants > ctx.resource().getCapacity()) {
            throw new AppException(
                    ErrorCode.VALIDATION_ERROR,
                    String.format(
                            "Số người tham gia (%d) vượt quá sức chứa tối đa (%d người)",
                            effectiveParticipants, ctx.resource().getCapacity()
                    )
            );
        }

        String effectiveName = firstNonBlank(request.guestName(), booking.getGuestName());
        String effectivePhone = firstNonBlank(request.guestPhone(), booking.getGuestPhone());
        String effectiveEmail = normalizeEmailOrNull(firstNonBlank(request.guestEmail(), booking.getGuestEmail()));

        if (effectiveCustomerId != null) {
            AppUser user = appUserRepository.findById(effectiveCustomerId).orElse(null);
            if (user != null) {
                if (effectiveName == null) {
                    effectiveName = trimToNull(user.getFullName());
                }
                if (effectivePhone == null) {
                    effectivePhone = trimToNull(user.getPhone());
                }
                if (effectiveEmail == null) {
                    effectiveEmail = normalizeEmailOrNull(user.getEmail());
                }
            }
        } else {
            if (effectiveName == null) {
                throw new AppException(ErrorCode.VALIDATION_ERROR, "Vui lòng nhập họ tên khách đặt chỗ");
            }
            if (effectivePhone == null && effectiveEmail == null) {
                throw new AppException(
                        ErrorCode.VALIDATION_ERROR,
                        "Vui lòng nhập ít nhất số điện thoại hoặc email liên hệ"
                );
            }
        }

        CustomerFlagService.CustomerFlagEvaluation flagEval = customerFlagService.evaluateForTenant(
                booking.getTenantId(), effectiveEmail, effectivePhone
        );
        if (flagEval.isBlocked()) {
            cancelBlockedHold(booking, now);
            throw new AppException(ErrorCode.CUSTOMER_BLOCKED);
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

        boolean upgradedByFlag = false;
        if (flagEval.requiresDeposit() && booking.getDepositRequired() == 0 && booking.getPriceTotal() > 0) {
            booking.setDepositRequired(flagEval.resolveEffectiveDeposit(booking.getPriceTotal(), 0L));
            bookingRepository.saveAndFlush(booking);
            upgradedByFlag = true;
        }

        if (booking.getDepositRequired() > 0) {
            BookingPaymentSummary paymentSummary = loadPaymentSummary(booking);
            if (paymentSummary.netPaid() < booking.getDepositRequired()) {
                String msg = upgradedByFlag
                        ? String.format(
                                "Tài khoản/SĐT này cần thanh toán cọc bắt buộc %,d VNĐ trước khi xác nhận đơn",
                                booking.getDepositRequired()
                        )
                        : String.format(
                                "Đơn đặt chỗ yêu cầu thanh toán cọc %,d VNĐ trước khi xác nhận",
                                booking.getDepositRequired()
                        );
                throw new AppException(ErrorCode.DEPOSIT_PAYMENT_REQUIRED, msg);
            }
        }

        String rawManageToken = HashUtils.generateSecureToken();
        String manageTokenHash = HashUtils.sha256Hex(rawManageToken);

        booking.setStatus(BookingStatus.CONFIRMED);
        booking.setConfirmedAt(now);
        booking.setHoldTokenHash(null);
        booking.setHoldExpiresAt(null);
        booking.setManageTokenHash(manageTokenHash);

        Booking saved = bookingRepository.saveAndFlush(booking);

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("code", saved.getCode());
        detail.put("confirmedAt", now.toString());
        detail.put("priceTotal", saved.getPriceTotal());
        detail.put("depositRequired", saved.getDepositRequired());

        bookingEventRepository.save(BookingEvent.builder()
                .tenantId(saved.getTenantId())
                .bookingId(saved.getId())
                .eventType("BOOKING_CONFIRMED")
                .fromStatus(BookingStatus.HELD.name())
                .toStatus(BookingStatus.CONFIRMED.name())
                .actorType(BookingActorType.CUSTOMER)
                .actorUserId(effectiveCustomerId)
                .detail(detail)
                .createdAt(now)
                .build());

        if (effectiveEmail != null) {
            enqueueOutboxEmail(
                    saved,
                    ctx,
                    effectiveEmail,
                    "BOOKING_CONFIRMED",
                    String.format("[ĐặtChỗ] Xác nhận đặt chỗ %s tại %s", saved.getCode(), ctx.venue().getName()),
                    now
            );
        }

        return new BookingConfirmResponse(toPublicDetail(saved, ctx, now), rawManageToken);
    }

    /**
     * Cấp một lần {@code manageToken} và chi tiết vé đã xác nhận cho phiên trình duyệt đang giữ
     * {@code holdToken} sau khi đơn được xác nhận tự động qua Webhook hoặc nhân viên thu cọc.
     */
    @Transactional
    public BookingConfirmResponse claimConfirmedTicket(
            UUID bookingId,
            String rawHoldToken,
            UUID authenticatedUserId
    ) {
        Booking booking = bookingRepository.findByIdForUpdate(bookingId)
                .orElseThrow(() -> new AppException(ErrorCode.BOOKING_NOT_FOUND));

        if (booking.getStatus() == BookingStatus.HELD) {
            throw new AppException(ErrorCode.DEPOSIT_PAYMENT_REQUIRED, "Đơn đặt chỗ đang chờ xác nhận thanh toán cọc");
        }
        if (booking.getStatus() == BookingStatus.EXPIRED) {
            throw new AppException(ErrorCode.HOLD_EXPIRED);
        }
        if (booking.getStatus() != BookingStatus.CONFIRMED && booking.getStatus() != BookingStatus.COMPLETED) {
            throw new AppException(ErrorCode.INVALID_BOOKING_STATUS);
        }

        verifyHoldToken(booking, rawHoldToken);

        if (booking.getCustomerUserId() != null
                && authenticatedUserId != null
                && !booking.getCustomerUserId().equals(authenticatedUserId)) {
            throw new AppException(ErrorCode.FORBIDDEN, "Bạn không có quyền nhận vé của phiên đặt chỗ này");
        }

        String rawManageToken = HashUtils.generateSecureToken();
        booking.setManageTokenHash(HashUtils.sha256Hex(rawManageToken));
        booking.setHoldTokenHash(null);
        Booking saved = bookingRepository.saveAndFlush(booking);

        BookingContext ctx = loadBookingContext(saved);
        return new BookingConfirmResponse(toPublicDetail(saved, ctx, Instant.now(clock)), rawManageToken);
    }

    @Transactional
    public void releaseHold(UUID bookingId, String rawHoldToken, UUID authenticatedUserId) {
        Booking booking = bookingRepository.findByIdForUpdate(bookingId)
                .orElseThrow(() -> new AppException(ErrorCode.BOOKING_NOT_FOUND));

        if (booking.getStatus() != BookingStatus.HELD) {
            throw new AppException(ErrorCode.INVALID_BOOKING_STATUS, "Chỉ có thể nhả phiên đang giữ chỗ");
        }

        verifyHoldToken(booking, rawHoldToken);

        if (booking.getCustomerUserId() != null
                && authenticatedUserId != null
                && !booking.getCustomerUserId().equals(authenticatedUserId)) {
            throw new AppException(ErrorCode.FORBIDDEN, "Bạn không có quyền hủy phiên giữ chỗ này");
        }

        Instant now = Instant.now(clock);
        booking.setStatus(BookingStatus.CANCELLED);
        booking.setCancelledAt(now);
        booking.setCancelledBy(CancelledBy.CUSTOMER);
        booking.setCancelReason("Khách hủy giữ chỗ tạm");
        booking.setHoldTokenHash(null);
        booking.setHoldExpiresAt(null);
        bookingRepository.saveAndFlush(booking);

        bookingEventRepository.save(BookingEvent.builder()
                .tenantId(booking.getTenantId())
                .bookingId(booking.getId())
                .eventType("BOOKING_HOLD_RELEASED")
                .fromStatus(BookingStatus.HELD.name())
                .toStatus(BookingStatus.CANCELLED.name())
                .actorType(BookingActorType.CUSTOMER)
                .actorUserId(authenticatedUserId)
                .detail(Map.of("cancelledAt", now.toString()))
                .createdAt(now)
                .build());
    }

    @Transactional(readOnly = true)
    public PublicBookingDetailResponse getByManageToken(String rawManageToken) {
        String tokenHash = hashManageTokenOrThrow(rawManageToken);
        Booking booking = bookingRepository.findByManageTokenHash(tokenHash)
                .orElseThrow(() -> new AppException(ErrorCode.BOOKING_NOT_FOUND));

        BookingContext ctx = loadBookingContext(booking);
        return toPublicDetail(booking, ctx, Instant.now(clock));
    }

    @Transactional
    public PublicBookingDetailResponse cancelByManageToken(
            String rawManageToken,
            CancelPublicBookingRequest request
    ) {
        String tokenHash = hashManageTokenOrThrow(rawManageToken);
        Booking booking = bookingRepository.findByManageTokenHashForUpdate(tokenHash)
                .orElseThrow(() -> new AppException(ErrorCode.BOOKING_NOT_FOUND));

        if (booking.getStatus() == BookingStatus.CANCELLED) {
            throw new AppException(ErrorCode.BOOKING_ALREADY_CANCELLED);
        }
        if (booking.getStatus() != BookingStatus.CONFIRMED) {
            throw new AppException(ErrorCode.INVALID_BOOKING_STATUS, "Đơn đặt chỗ không ở trạng thái có thể hủy");
        }
        if (booking.getCheckedInAt() != null) {
            throw new AppException(ErrorCode.INVALID_BOOKING_STATUS, "Đơn đã check-in tại sân không thể tự hủy");
        }

        BookingContext ctx = loadBookingContext(booking);
        Instant now = Instant.now(clock);
        int freeCancelHours = ctx.policy() == null
                ? BookingPolicy.DEFAULT_FREE_CANCEL_HOURS
                : ctx.policy().getFreeCancelHours();
        Instant freeCancelDeadline = booking.getStartAt().minus(Duration.ofHours(freeCancelHours));

        if (now.isAfter(freeCancelDeadline)) {
            throw new AppException(
                    ErrorCode.CANCELLATION_DEADLINE_PASSED,
                    String.format(
                            "Đã quá thời hạn hủy miễn phí trước %d giờ. Vui lòng liên hệ cơ sở để được hỗ trợ.",
                            freeCancelHours
                    )
            );
        }

        String reason = request == null ? null : trimToNull(request.reason());
        booking.setStatus(BookingStatus.CANCELLED);
        booking.setCancelledAt(now);
        booking.setCancelledBy(CancelledBy.CUSTOMER);
        booking.setCancelReason(reason);

        Booking saved = bookingRepository.saveAndFlush(booking);

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("cancelledBy", CancelledBy.CUSTOMER.name());
        detail.put("cancelledAt", now.toString());
        if (reason != null) {
            detail.put("reason", reason);
        }

        bookingEventRepository.save(BookingEvent.builder()
                .tenantId(saved.getTenantId())
                .bookingId(saved.getId())
                .eventType("BOOKING_CANCELLED")
                .fromStatus(BookingStatus.CONFIRMED.name())
                .toStatus(BookingStatus.CANCELLED.name())
                .actorType(BookingActorType.CUSTOMER)
                .actorUserId(saved.getCustomerUserId())
                .detail(detail)
                .createdAt(now)
                .build());

        if (saved.getGuestEmail() != null && !saved.getGuestEmail().isBlank()) {
            enqueueOutboxEmail(
                    saved,
                    ctx,
                    saved.getGuestEmail(),
                    "BOOKING_CANCELLED",
                    String.format("[ĐặtChỗ] Đã hủy đơn đặt chỗ %s tại %s", saved.getCode(), ctx.venue().getName()),
                    now
            );
        }

        return toPublicDetail(saved, ctx, now);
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

    private void cancelBlockedHold(Booking booking, Instant now) {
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
    }

    private void markHoldExpired(Booking booking, Instant now) {
        booking.setStatus(BookingStatus.EXPIRED);
        bookingRepository.saveAndFlush(booking);

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("reason", "HOLD_EXPIRED_ON_CONFIRM");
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

    private String hashManageTokenOrThrow(String rawManageToken) {
        if (rawManageToken == null || rawManageToken.isBlank()) {
            throw new AppException(ErrorCode.BOOKING_NOT_FOUND);
        }
        return HashUtils.sha256Hex(rawManageToken.trim());
    }

    private BookingContext loadBookingContext(Booking booking) {
        Venue venue = venueRepository.findById(booking.getVenueId())
                .orElseThrow(() -> new AppException(ErrorCode.VENUE_NOT_FOUND));
        Resource resource = resourceRepository.findById(booking.getResourceId())
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND));
        ResourceType resourceType = resourceTypeRepository.findById(resource.getResourceTypeId())
                .orElse(null);
        BookingPolicy policy = bookingPolicyRepository
                .findByVenueIdAndResourceTypeIdAndTenantId(
                        booking.getVenueId(), resource.getResourceTypeId(), booking.getTenantId()
                )
                .orElse(null);
        return new BookingContext(venue, resource, resourceType, policy);
    }

    private PublicBookingDetailResponse toPublicDetail(Booking booking, BookingContext ctx, Instant now) {
        ZoneId venueZone = resolveZone(ctx.venue());
        ZonedDateTime startZdt = booking.getStartAt().atZone(venueZone);
        ZonedDateTime endZdt = booking.getEndAt().atZone(venueZone);
        long durationMinutes = Duration.between(booking.getStartAt(), booking.getEndAt()).toMinutes();

        int freeCancelHours = ctx.policy() == null
                ? BookingPolicy.DEFAULT_FREE_CANCEL_HOURS
                : ctx.policy().getFreeCancelHours();
        Instant freeCancelDeadline = booking.getStartAt().minus(Duration.ofHours(freeCancelHours));
        boolean freeCancelEligible = !now.isAfter(freeCancelDeadline);
        boolean canCancel = booking.getStatus() == BookingStatus.CONFIRMED
                && booking.getCheckedInAt() == null
                && freeCancelEligible;
        BookingPaymentSummary paymentSummary = loadPaymentSummary(booking);

        return new PublicBookingDetailResponse(
                booking.getId(),
                booking.getCode(),
                booking.getStatus(),
                booking.getSource(),
                ctx.venue().getId(),
                ctx.venue().getSlug(),
                ctx.venue().getName(),
                formatVenueAddress(ctx.venue()),
                ctx.venue().getPhone(),
                ctx.venue().getTimezone(),
                ctx.resource().getId(),
                ctx.resource().getName(),
                ctx.resourceType() == null ? null : ctx.resourceType().getName(),
                startZdt.toLocalDate(),
                startZdt.toLocalTime(),
                endZdt.toLocalTime(),
                booking.getStartAt(),
                booking.getEndAt(),
                durationMinutes,
                booking.getGuestName(),
                booking.getGuestPhone(),
                booking.getGuestEmail(),
                booking.getParticipants(),
                booking.getPurpose(),
                booking.getNote(),
                booking.getPriceTotal(),
                booking.getDepositRequired(),
                paymentSummary.netPaid(),
                paymentSummary.paymentStatus(),
                booking.getPriceBreakdown() == null ? List.of() : booking.getPriceBreakdown(),
                booking.getConfirmedAt(),
                booking.getCheckedInAt(),
                booking.getCancelledAt(),
                booking.getCancelledBy(),
                booking.getCancelReason(),
                freeCancelHours,
                freeCancelDeadline,
                canCancel,
                freeCancelEligible,
                booking.getCreatedAt()
        );
    }

    private BookingPaymentSummary loadPaymentSummary(Booking booking) {
        return bookingPaymentSummaryRepository.findByBookingId(booking.getId())
                .orElseGet(() -> BookingPaymentSummary.defaultFor(booking.getId(), booking.getPriceTotal()));
    }

    private void enqueueOutboxEmail(
            Booking booking,
            BookingContext ctx,
            String toEmail,
            String template,
            String subject,
            Instant now
    ) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("bookingId", booking.getId().toString());
        payload.put("code", booking.getCode());
        payload.put("venueName", ctx.venue().getName());
        payload.put("resourceName", ctx.resource().getName());
        payload.put("startAt", booking.getStartAt().toString());
        payload.put("endAt", booking.getEndAt().toString());
        payload.put("priceTotal", booking.getPriceTotal());
        payload.put("depositRequired", booking.getDepositRequired());

        emailOutboxRepository.save(EmailOutbox.builder()
                .tenantId(booking.getTenantId())
                .toEmail(toEmail)
                .template(template)
                .subject(subject)
                .payload(payload)
                .status(EmailStatus.PENDING)
                .nextAttemptAt(now)
                .createdAt(now)
                .build());
    }

    private String formatVenueAddress(Venue venue) {
        List<String> parts = new ArrayList<>();
        if (trimToNull(venue.getAddress()) != null) parts.add(venue.getAddress().trim());
        if (trimToNull(venue.getWard()) != null) parts.add(venue.getWard().trim());
        if (trimToNull(venue.getDistrict()) != null) parts.add(venue.getDistrict().trim());
        if (trimToNull(venue.getCity()) != null) parts.add(venue.getCity().trim());
        return String.join(", ", parts);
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

    private String firstNonBlank(String primary, String fallback) {
        String first = trimToNull(primary);
        return first != null ? first : trimToNull(fallback);
    }

    private String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String normalizeEmailOrNull(String email) {
        String trimmed = trimToNull(email);
        return trimmed == null ? null : trimmed.toLowerCase(Locale.ROOT);
    }

    private record BookingContext(
            Venue venue,
            Resource resource,
            ResourceType resourceType,
            BookingPolicy policy
    ) {
    }
}
