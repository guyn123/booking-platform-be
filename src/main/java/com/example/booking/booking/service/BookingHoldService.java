package com.example.booking.booking.service;

import com.example.booking.auth.entity.AppUser;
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
import com.example.booking.pricing.dto.PriceBreakdownItem;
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
import com.example.booking.venue.entity.Venue;
import com.example.booking.venue.entity.VenueOpeningHours;
import com.example.booking.venue.entity.enums.VenueStatus;
import com.example.booking.venue.repository.VenueOpeningHoursRepository;
import com.example.booking.venue.repository.VenueRepository;
import com.example.booking.venue.service.AvailabilitySlotBuilder;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.sql.SQLException;
import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;

/**
 * Nghiệp vụ giữ chỗ tạm thời ({@code status = HELD}) chống trùng lịch:
 * - Khóa bi quan theo dòng {@code resource} kết hợp ràng buộc GiST {@code booking_no_overlap} ở PostgreSQL.
 * - Tự nhả các phiên {@code HELD} đã quá hạn ngay trong giao dịch để tránh từ chối oan trước chu kỳ reaper.
 * - Kiểm tra toàn bộ chính sách {@link BookingPolicy}, giờ mở cửa, bội số {@code slot_minutes} và tính giá chuẩn.
 */
@Service
@RequiredArgsConstructor
public class BookingHoldService {

    private static final String CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final int CODE_RANDOM_LENGTH = 8;
    private static final int MAX_CODE_GENERATION_ATTEMPTS = 5;
    private static final String PG_EXCLUSION_VIOLATION_SQL_STATE = "23P01";
    private static final BigDecimal MINUTES_PER_HOUR = BigDecimal.valueOf(60);
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final ResourceRepository resourceRepository;
    private final ResourceTypeRepository resourceTypeRepository;
    private final VenueRepository venueRepository;
    private final TenantRepository tenantRepository;
    private final VenueOpeningHoursRepository openingHoursRepository;
    private final BookingPolicyRepository bookingPolicyRepository;
    private final PricingRuleRepository pricingRuleRepository;
    private final BookingRepository bookingRepository;
    private final BookingEventRepository bookingEventRepository;
    private final AppUserRepository appUserRepository;
    private final CustomerFlagService customerFlagService;
    private final PricingCalculatorService pricingCalculatorService;
    private final Clock clock;

    @Transactional
    public BookingHoldResponse createHold(CreateBookingHoldRequest request, UUID authenticatedUserId) {
        if (request == null || request.startTime() == null || request.endTime() == null
                || !request.startTime().isBefore(request.endTime())) {
            throw new AppException(ErrorCode.INVALID_BOOKING_TIME, "Giờ bắt đầu phải sớm hơn giờ kết thúc");
        }

        // Lock target resource row to serialize concurrent holds for the same court/room
        Resource resource = resourceRepository.findByIdForUpdate(request.resourceId())
                .filter(Resource::isActive)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND));

        Venue venue = venueRepository.findById(resource.getVenueId())
                .filter(v -> v.getStatus() == VenueStatus.ACTIVE)
                .orElseThrow(() -> new AppException(ErrorCode.VENUE_NOT_FOUND));

        Tenant tenant = tenantRepository.findById(venue.getTenantId())
                .filter(t -> t.getStatus() == TenantStatus.ACTIVE)
                .orElseThrow(() -> new AppException(ErrorCode.VENUE_NOT_FOUND));

        ResourceType resourceType = resourceTypeRepository.findById(resource.getResourceTypeId())
                .filter(ResourceType::isActive)
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_TYPE_NOT_FOUND));

        validateParticipants(request.participants(), resource.getCapacity());

        ZoneId venueZone = resolveZone(venue);
        LocalDate date = request.date();
        short dayOfWeek = (short) date.getDayOfWeek().getValue();

        VenueOpeningHours dayHours = openingHoursRepository
                .findAllByVenueIdAndTenantIdOrderByDayOfWeekAsc(venue.getId(), tenant.getId())
                .stream()
                .filter(h -> h.getDayOfWeek() == dayOfWeek)
                .findFirst()
                .orElseThrow(() -> new AppException(
                        ErrorCode.OUTSIDE_OPENING_HOURS,
                        "Cơ sở không mở cửa vào ngày đã chọn"
                ));

        validateWithinOpeningHoursAndSlotGrid(
                request.startTime(),
                request.endTime(),
                dayHours,
                resourceType.getSlotMinutes()
        );

        long durationMinutes = Duration.between(request.startTime(), request.endTime()).toMinutes();
        Instant now = Instant.now(clock);
        Instant startAt = ZonedDateTime.of(date, request.startTime(), venueZone).toInstant();
        Instant endAt = ZonedDateTime.of(date, request.endTime(), venueZone).toInstant();

        BookingPolicy policy = bookingPolicyRepository
                .findByVenueIdAndResourceTypeIdAndTenantId(venue.getId(), resourceType.getId(), tenant.getId())
                .orElse(null);

        String effectiveEmail = normalizeEmailOrNull(request.guestEmail());
        String effectivePhone = trimToNull(request.guestPhone());
        if (authenticatedUserId != null && (effectiveEmail == null || effectivePhone == null)) {
            AppUser user = appUserRepository.findById(authenticatedUserId).orElse(null);
            if (user != null) {
                if (effectiveEmail == null) effectiveEmail = normalizeEmailOrNull(user.getEmail());
                if (effectivePhone == null) effectivePhone = trimToNull(user.getPhone());
            }
        }

        CustomerFlagService.CustomerFlagEvaluation flagEval = customerFlagService.evaluateForTenant(
                tenant.getId(), effectiveEmail, effectivePhone
        );
        if (flagEval.isBlocked()) {
            throw new AppException(ErrorCode.CUSTOMER_BLOCKED);
        }

        validateBookingPolicy(
                policy,
                venue.getId(),
                date,
                venueZone,
                startAt,
                durationMinutes,
                now,
                authenticatedUserId,
                effectiveEmail,
                effectivePhone
        );

        // Expire any stale holds overlapping this resource window immediately so GiST index stays clean
        expireStaleOverlappingHoldsInline(resource.getId(), startAt, endAt, now);

        boolean alreadyTaken = bookingRepository.existsOverlappingOccupyingBooking(
                resource.getId(),
                startAt,
                endAt,
                AvailabilitySlotBuilder.CONFIRMED_BLOCKING_STATUSES,
                now
        );
        if (alreadyTaken) {
            throw new AppException(ErrorCode.SLOT_ALREADY_TAKEN);
        }

        List<PricingRule> activeRules = pricingRuleRepository.findAllByVenueIdAndActiveTrue(venue.getId());
        PriceCalculationResult priceResult = pricingCalculatorService.calculate(
                resource,
                date,
                request.startTime(),
                request.endTime(),
                activeRules,
                policy
        );

        long effectiveDepositRequired = flagEval.resolveEffectiveDeposit(
                priceResult.priceTotal(),
                priceResult.depositRequired()
        );
        short effectiveDepositPercent = flagEval.resolveEffectiveDepositPercent(
                priceResult.priceTotal(),
                priceResult.depositPercent(),
                priceResult.depositRequired()
        );

        short holdMinutes = policy == null ? BookingPolicy.DEFAULT_HOLD_MINUTES : policy.getHoldMinutes();
        int freeCancelHours = policy == null ? BookingPolicy.DEFAULT_FREE_CANCEL_HOURS : policy.getFreeCancelHours();
        boolean requireLogin = policy != null && policy.isRequireLogin();

        Instant holdExpiresAt = now.plus(Duration.ofMinutes(holdMinutes));
        String rawHoldToken = HashUtils.generateSecureToken();
        String holdTokenHash = HashUtils.sha256Hex(rawHoldToken);
        String bookingCode = generateUniqueBookingCode();

        Booking booking = Booking.builder()
                .tenantId(tenant.getId())
                .venueId(venue.getId())
                .resourceId(resource.getId())
                .code(bookingCode)
                .status(BookingStatus.HELD)
                .source(BookingSource.ONLINE)
                .startAt(startAt)
                .endAt(endAt)
                .customerUserId(authenticatedUserId)
                .guestName(trimToNull(request.guestName()))
                .guestPhone(trimToNull(request.guestPhone()))
                .guestEmail(normalizeEmailOrNull(request.guestEmail()))
                .participants(request.participants())
                .purpose(trimToNull(request.purpose()))
                .note(trimToNull(request.note()))
                .priceTotal(priceResult.priceTotal())
                .depositRequired(effectiveDepositRequired)
                .priceBreakdown(toBreakdownMaps(priceResult.priceBreakdown()))
                .holdExpiresAt(holdExpiresAt)
                .holdTokenHash(holdTokenHash)
                .createdAt(now)
                .updatedAt(now)
                .build();

        Booking saved;
        try {
            saved = bookingRepository.saveAndFlush(booking);
        } catch (DataIntegrityViolationException ex) {
            if (isOverlapConstraintViolation(ex)) {
                throw new AppException(ErrorCode.SLOT_ALREADY_TAKEN);
            }
            throw ex;
        }

        Map<String, Object> eventDetail = new LinkedHashMap<>();
        eventDetail.put("holdMinutes", holdMinutes);
        eventDetail.put("holdExpiresAt", holdExpiresAt.toString());
        eventDetail.put("priceTotal", priceResult.priceTotal());
        eventDetail.put("depositRequired", effectiveDepositRequired);
        if (flagEval.requiresDeposit() && effectiveDepositRequired > priceResult.depositRequired()) {
            eventDetail.put("forcedDepositByFlag", true);
        }

        bookingEventRepository.save(BookingEvent.builder()
                .tenantId(tenant.getId())
                .bookingId(saved.getId())
                .eventType("BOOKING_HELD")
                .fromStatus(null)
                .toStatus(BookingStatus.HELD.name())
                .actorType(BookingActorType.CUSTOMER)
                .actorUserId(authenticatedUserId)
                .detail(eventDetail)
                .createdAt(now)
                .build());

        return new BookingHoldResponse(
                saved.getId(),
                saved.getCode(),
                saved.getStatus(),
                venue.getId(),
                venue.getSlug(),
                venue.getName(),
                resource.getId(),
                resource.getName(),
                resourceType.getName(),
                date,
                request.startTime(),
                request.endTime(),
                startAt,
                endAt,
                durationMinutes,
                priceResult.priceTotal(),
                effectiveDepositRequired,
                effectiveDepositPercent,
                priceResult.priceBreakdown(),
                holdMinutes,
                holdExpiresAt,
                rawHoldToken,
                requireLogin,
                freeCancelHours
        );
    }

    private void expireStaleOverlappingHoldsInline(UUID resourceId, Instant startAt, Instant endAt, Instant now) {
        List<Booking> staleHolds = bookingRepository.findExpiredOverlappingHoldsForResource(
                resourceId, startAt, endAt, now
        );
        if (staleHolds.isEmpty()) {
            return;
        }
        for (Booking stale : staleHolds) {
            stale.setStatus(BookingStatus.EXPIRED);
            bookingRepository.saveAndFlush(stale);

            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("reason", "HOLD_EXPIRED_INLINE");
            if (stale.getHoldExpiresAt() != null) {
                detail.put("holdExpiresAt", stale.getHoldExpiresAt().toString());
            }
            detail.put("expiredAt", now.toString());

            bookingEventRepository.save(BookingEvent.builder()
                    .tenantId(stale.getTenantId())
                    .bookingId(stale.getId())
                    .eventType("BOOKING_EXPIRED")
                    .fromStatus(BookingStatus.HELD.name())
                    .toStatus(BookingStatus.EXPIRED.name())
                    .actorType(BookingActorType.SYSTEM)
                    .actorUserId(null)
                    .detail(detail)
                    .createdAt(now)
                    .build());
        }
    }

    private void validateParticipants(Short participants, Integer capacity) {
        if (participants != null && capacity != null && participants > capacity) {
            throw new AppException(
                    ErrorCode.VALIDATION_ERROR,
                    String.format("Số người tham gia (%d) vượt quá sức chứa tối đa (%d người)", participants, capacity)
            );
        }
    }

    private void validateWithinOpeningHoursAndSlotGrid(
            LocalTime startTime,
            LocalTime endTime,
            VenueOpeningHours dayHours,
            short slotMinutes
    ) {
        if (startTime.isBefore(dayHours.getOpenTime()) || endTime.isAfter(dayHours.getCloseTime())) {
            throw new AppException(
                    ErrorCode.OUTSIDE_OPENING_HOURS,
                    String.format(
                            "Khung giờ đặt phải nằm trong giờ mở cửa (%s – %s)",
                            dayHours.getOpenTime(), dayHours.getCloseTime()
                    )
            );
        }

        if (startTime.getSecond() != 0 || startTime.getNano() != 0
                || endTime.getSecond() != 0 || endTime.getNano() != 0) {
            throw new AppException(ErrorCode.INVALID_BOOKING_TIME, "Giờ đặt không được chứa phần giây");
        }

        int openMin = dayHours.getOpenTime().getHour() * 60 + dayHours.getOpenTime().getMinute();
        int startMin = startTime.getHour() * 60 + startTime.getMinute();
        int endMin = endTime.getHour() * 60 + endTime.getMinute();
        int durationMin = endMin - startMin;

        if ((startMin - openMin) % slotMinutes != 0 || durationMin % slotMinutes != 0) {
            throw new AppException(
                    ErrorCode.INVALID_BOOKING_TIME,
                    String.format("Khung giờ đặt phải khớp theo từng khung %d phút tính từ %s", slotMinutes, dayHours.getOpenTime())
            );
        }
    }

    private void validateBookingPolicy(
            BookingPolicy policy,
            UUID venueId,
            LocalDate date,
            ZoneId venueZone,
            Instant startAt,
            long durationMinutes,
            Instant now,
            UUID authenticatedUserId,
            String guestEmail,
            String guestPhone
    ) {
        boolean requireLogin = policy != null && policy.isRequireLogin();
        if (requireLogin && authenticatedUserId == null) {
            throw new AppException(
                    ErrorCode.UNAUTHORIZED,
                    "Cơ sở yêu cầu đăng nhập tài khoản trước khi giữ chỗ"
            );
        }

        Short minDuration = policy == null ? null : policy.getMinDurationMinutes();
        if (minDuration != null && durationMinutes < minDuration) {
            throw new AppException(
                    ErrorCode.BOOKING_POLICY_VIOLATION,
                    String.format("Thời lượng đặt tối thiểu là %d phút", minDuration)
            );
        }

        Short maxDuration = policy == null ? null : policy.getMaxDurationMinutes();
        if (maxDuration != null && durationMinutes > maxDuration) {
            throw new AppException(
                    ErrorCode.BOOKING_POLICY_VIOLATION,
                    String.format("Thời lượng đặt tối đa mỗi lượt là %d phút", maxDuration)
            );
        }

        int minAdvanceMinutes = policy == null
                ? BookingPolicy.DEFAULT_MIN_ADVANCE_MINUTES
                : policy.getMinAdvanceMinutes();
        Instant earliestBookableAt = now.plus(Duration.ofMinutes(minAdvanceMinutes));
        if (startAt.isBefore(earliestBookableAt)) {
            throw new AppException(
                    ErrorCode.BOOKING_POLICY_VIOLATION,
                    minAdvanceMinutes > 0
                            ? String.format("Cần đặt trước tối thiểu %d phút so với giờ bắt đầu", minAdvanceMinutes)
                            : "Không thể đặt khung giờ đã trôi qua"
            );
        }

        int maxAdvanceDays = policy == null
                ? BookingPolicy.DEFAULT_MAX_ADVANCE_DAYS
                : policy.getMaxAdvanceDays();
        LocalDate todayInVenueZone = now.atZone(venueZone).toLocalDate();
        if (date.isAfter(todayInVenueZone.plusDays(maxAdvanceDays))) {
            throw new AppException(
                    ErrorCode.BOOKING_POLICY_VIOLATION,
                    String.format("Chỉ được đặt trước tối đa %d ngày", maxAdvanceDays)
            );
        }

        BigDecimal maxHoursPerWeek = policy == null ? null : policy.getMaxHoursPerWeek();
        if (maxHoursPerWeek != null) {
            validateWeeklyHoursLimit(
                    venueId, date, venueZone, durationMinutes, maxHoursPerWeek,
                    now, authenticatedUserId, guestEmail, guestPhone
            );
        }
    }

    private void validateWeeklyHoursLimit(
            UUID venueId,
            LocalDate date,
            ZoneId venueZone,
            long requestedDurationMinutes,
            BigDecimal maxHoursPerWeek,
            Instant now,
            UUID authenticatedUserId,
            String guestEmail,
            String guestPhone
    ) {
        LocalDate weekMonday = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        Instant weekStart = weekMonday.atStartOfDay(venueZone).toInstant();
        Instant weekEnd = weekMonday.plusWeeks(1).atStartOfDay(venueZone).toInstant();

        List<Booking> existingWeekly;
        if (authenticatedUserId != null) {
            existingWeekly = bookingRepository.findActiveBookingsInWeekByCustomerUser(
                    venueId, authenticatedUserId, weekStart, weekEnd,
                    AvailabilitySlotBuilder.CONFIRMED_BLOCKING_STATUSES, now
            );
        } else if (guestEmail != null) {
            existingWeekly = bookingRepository.findActiveBookingsInWeekByGuestEmail(
                    venueId, guestEmail, weekStart, weekEnd,
                    AvailabilitySlotBuilder.CONFIRMED_BLOCKING_STATUSES, now
            );
        } else if (guestPhone != null) {
            existingWeekly = bookingRepository.findActiveBookingsInWeekByGuestPhone(
                    venueId, guestPhone, weekStart, weekEnd,
                    AvailabilitySlotBuilder.CONFIRMED_BLOCKING_STATUSES, now
            );
        } else {
            existingWeekly = List.of();
        }

        long existingMinutes = existingWeekly.stream()
                .mapToLong(b -> Duration.between(b.getStartAt(), b.getEndAt()).toMinutes())
                .sum();

        BigDecimal totalMinutesAfter = BigDecimal.valueOf(existingMinutes + requestedDurationMinutes);
        BigDecimal limitMinutes = maxHoursPerWeek.multiply(MINUTES_PER_HOUR);

        if (totalMinutesAfter.compareTo(limitMinutes) > 0) {
            throw new AppException(
                    ErrorCode.BOOKING_POLICY_VIOLATION,
                    String.format("Vượt quá giới hạn tối đa %s giờ đặt trong tuần tại cơ sở này", maxHoursPerWeek.stripTrailingZeros().toPlainString())
            );
        }
    }

    private boolean isOverlapConstraintViolation(Throwable throwable) {
        Throwable cursor = throwable;
        while (cursor != null) {
            if (cursor instanceof SQLException sqlEx
                    && PG_EXCLUSION_VIOLATION_SQL_STATE.equals(sqlEx.getSQLState())) {
                return true;
            }
            String message = cursor.getMessage();
            if (message != null && message.toLowerCase(Locale.ROOT).contains("booking_no_overlap")) {
                return true;
            }
            cursor = cursor.getCause();
        }
        return false;
    }

    private String generateUniqueBookingCode() {
        for (int attempt = 0; attempt < MAX_CODE_GENERATION_ATTEMPTS; attempt++) {
            StringBuilder sb = new StringBuilder("DC-");
            for (int i = 0; i < CODE_RANDOM_LENGTH; i++) {
                sb.append(CODE_ALPHABET.charAt(SECURE_RANDOM.nextInt(CODE_ALPHABET.length())));
            }
            String candidate = sb.toString();
            if (!bookingRepository.existsByCode(candidate)) {
                return candidate;
            }
        }
        return "DC-" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase(Locale.ROOT);
    }

    private List<Map<String, Object>> toBreakdownMaps(List<PriceBreakdownItem> breakdown) {
        if (breakdown == null || breakdown.isEmpty()) {
            return new ArrayList<>();
        }
        List<Map<String, Object>> result = new ArrayList<>(breakdown.size());
        for (PriceBreakdownItem item : breakdown) {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("ruleId", item.ruleId() == null ? null : item.ruleId().toString());
            map.put("ruleName", item.ruleName());
            map.put("date", item.date() == null ? null : item.date().toString());
            map.put("startTime", item.startTime() == null ? null : item.startTime().toString());
            map.put("endTime", item.endTime() == null ? null : item.endTime().toString());
            map.put("durationMinutes", item.durationMinutes());
            map.put("pricePerHour", item.pricePerHour());
            map.put("amount", item.amount());
            result.add(map);
        }
        return result;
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

    private String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String normalizeEmailOrNull(String email) {
        String trimmed = trimToNull(email);
        return trimmed == null ? null : trimmed.toLowerCase(Locale.ROOT);
    }
}
