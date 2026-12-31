package com.example.booking.booking.service;

import com.example.booking.audit.service.AuditLogService;
import com.example.booking.auth.entity.AppUser;
import com.example.booking.auth.entity.enums.UserRole;
import com.example.booking.auth.repository.AppUserRepository;
import com.example.booking.booking.dto.*;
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
import com.example.booking.customerflag.dto.CustomerFlagSummary;
import com.example.booking.customerflag.entity.CustomerFlag;
import com.example.booking.customerflag.service.CustomerFlagService;
import com.example.booking.notification.entity.EmailOutbox;
import com.example.booking.notification.entity.enums.EmailStatus;
import com.example.booking.notification.repository.EmailOutboxRepository;
import com.example.booking.payment.dto.BookingPaymentSummary;
import com.example.booking.payment.repository.BookingPaymentSummaryRepository;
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
import com.example.booking.venue.entity.Venue;
import com.example.booking.venue.entity.VenueOpeningHours;
import com.example.booking.venue.repository.VenueOpeningHoursRepository;
import com.example.booking.venue.repository.VenueRepository;
import com.example.booking.venue.service.AvailabilitySlotBuilder;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.sql.SQLException;
import java.time.*;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Nghiệp vụ vận hành hằng ngày cho chủ cơ sở (OWNER) và nhân viên (STAFF):
 * - Xem lịch theo ngày dạng resource × timeline + thống kê doanh thu/trạng thái.
 * - Tạo đơn đặt tại quầy / qua điện thoại ({@code source = STAFF}, xác nhận ngay không cần OTP).
 * - Tra cứu theo mã, check-in tại quầy, đánh dấu hoàn thành và hủy đơn cô lập theo {@code tenant_id}.
 */
@Service
@RequiredArgsConstructor
public class ManageBookingService {

    private static final String CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final int CODE_RANDOM_LENGTH = 8;
    private static final int MAX_CODE_GENERATION_ATTEMPTS = 5;
    private static final String PG_EXCLUSION_VIOLATION_SQL_STATE = "23P01";
    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final VenueRepository venueRepository;
    private final VenueOpeningHoursRepository openingHoursRepository;
    private final ResourceRepository resourceRepository;
    private final ResourceTypeRepository resourceTypeRepository;
    private final BookingPolicyRepository bookingPolicyRepository;
    private final PricingRuleRepository pricingRuleRepository;
    private final BookingRepository bookingRepository;
    private final BookingEventRepository bookingEventRepository;
    private final EmailOutboxRepository emailOutboxRepository;
    private final BookingPaymentSummaryRepository bookingPaymentSummaryRepository;
    private final CustomerFlagService customerFlagService;
    private final AppUserRepository appUserRepository;
    private final PricingCalculatorService pricingCalculatorService;
    private final AuditLogService auditLogService;
    private final Clock clock;

    @Transactional(readOnly = true)
    public ManageVenueScheduleResponse getDailySchedule(
            UUID tenantId,
            UUID venueId,
            LocalDate date,
            boolean includeCancelled
    ) {
        UUID validTenantId = requireTenantId(tenantId);
        if (date == null) {
            throw new AppException(ErrorCode.VALIDATION_ERROR, "Ngày cần xem lịch không được để trống");
        }

        Venue venue = venueRepository.findByIdAndTenantId(venueId, validTenantId)
                .orElseThrow(() -> new AppException(ErrorCode.VENUE_NOT_FOUND));

        ZoneId venueZone = resolveZone(venue);
        short dayOfWeek = (short) date.getDayOfWeek().getValue();

        VenueOpeningHours dayHours = openingHoursRepository
                .findAllByVenueIdAndTenantIdOrderByDayOfWeekAsc(venue.getId(), validTenantId)
                .stream()
                .filter(h -> h.getDayOfWeek() == dayOfWeek)
                .findFirst()
                .orElse(null);

        List<Resource> resources = resourceRepository.findAllInVenue(venue.getId(), validTenantId, null, false);
        Map<UUID, Resource> resourceById = resources.stream()
                .collect(Collectors.toMap(Resource::getId, Function.identity(), (a, b) -> a, LinkedHashMap::new));

        Set<UUID> typeIds = resources.stream()
                .map(Resource::getResourceTypeId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<UUID, ResourceType> typeById = typeIds.isEmpty()
                ? Map.of()
                : resourceTypeRepository.findAllByIdIn(typeIds).stream()
                        .collect(Collectors.toMap(ResourceType::getId, Function.identity(), (a, b) -> a));

        Instant dayStart = date.atStartOfDay(venueZone).toInstant();
        Instant dayEnd = date.plusDays(1).atStartOfDay(venueZone).toInstant();
        Instant now = Instant.now(clock);

        List<Booking> dayBookings = bookingRepository.findDailyBookingsForVenue(
                venue.getId(), validTenantId, dayStart, dayEnd, now
        );
        List<UUID> dayBookingIds = dayBookings.stream().map(Booking::getId).toList();
        Map<UUID, BookingPaymentSummary> paymentSummaryByBookingId = dayBookingIds.isEmpty()
                ? Map.of()
                : bookingPaymentSummaryRepository.findByBookingIds(dayBookingIds);
        List<CustomerFlag> tenantFlags = dayBookings.isEmpty()
                ? List.of()
                : customerFlagService.findAllForTenant(validTenantId);

        int heldCount = 0;
        int confirmedCount = 0;
        int checkedInCount = 0;
        int completedCount = 0;
        int cancelledCount = 0;
        long expectedRevenue = 0L;

        Map<UUID, List<ManageBookingItemResponse>> itemsByResourceId = new LinkedHashMap<>();
        for (Booking booking : dayBookings) {
            BookingStatus status = booking.getStatus();
            if (status == BookingStatus.HELD) {
                heldCount++;
            } else if (status == BookingStatus.CONFIRMED) {
                confirmedCount++;
                expectedRevenue += booking.getPriceTotal();
                if (booking.getCheckedInAt() != null) {
                    checkedInCount++;
                }
            } else if (status == BookingStatus.COMPLETED) {
                completedCount++;
                expectedRevenue += booking.getPriceTotal();
                if (booking.getCheckedInAt() != null) {
                    checkedInCount++;
                }
            } else if (status == BookingStatus.CANCELLED) {
                cancelledCount++;
            }

            if (!includeCancelled && status == BookingStatus.CANCELLED) {
                continue;
            }

            Resource res = resourceById.get(booking.getResourceId());
            ResourceType rt = res == null ? null : typeById.get(res.getResourceTypeId());
            BookingPaymentSummary paymentSummary = paymentSummaryByBookingId.getOrDefault(
                    booking.getId(),
                    BookingPaymentSummary.defaultFor(booking.getId(), booking.getPriceTotal())
            );
            CustomerFlagSummary flagSummary = CustomerFlagService.matchSummaryFromList(
                    tenantFlags, booking.getGuestEmail(), booking.getGuestPhone()
            );
            ManageBookingItemResponse item = toBookingItem(booking, res, rt, venueZone, paymentSummary, flagSummary);
            itemsByResourceId.computeIfAbsent(booking.getResourceId(), k -> new ArrayList<>()).add(item);
        }

        int totalActiveBookings = heldCount + confirmedCount + completedCount;
        ManageVenueScheduleResponse.ScheduleStatsSummary stats =
                new ManageVenueScheduleResponse.ScheduleStatsSummary(
                        totalActiveBookings,
                        heldCount,
                        confirmedCount,
                        checkedInCount,
                        completedCount,
                        cancelledCount,
                        expectedRevenue
                );

        List<ManageResourceScheduleRow> rows = new ArrayList<>(resources.size());
        for (Resource resource : resources) {
            ResourceType rt = typeById.get(resource.getResourceTypeId());
            short slotMinutes = rt == null ? (short) 60 : rt.getSlotMinutes();
            String typeName = rt == null ? null : rt.getName();
            rows.add(new ManageResourceScheduleRow(
                    resource.getId(),
                    resource.getResourceTypeId(),
                    typeName,
                    resource.getName(),
                    resource.getCapacity(),
                    slotMinutes,
                    resource.isActive(),
                    itemsByResourceId.getOrDefault(resource.getId(), List.of())
            ));
        }

        return new ManageVenueScheduleResponse(
                venue.getId(),
                venue.getSlug(),
                venue.getName(),
                venue.getTimezone(),
                date,
                dayOfWeek,
                dayHours != null,
                dayHours == null ? null : dayHours.getOpenTime(),
                dayHours == null ? null : dayHours.getCloseTime(),
                stats,
                rows
        );
    }

    @Transactional
    public ManageBookingItemResponse createStaffBooking(
            UUID tenantId,
            UUID actorUserId,
            UserRole actorRole,
            UUID venueId,
            CreateStaffBookingRequest request
    ) {
        UUID validTenantId = requireTenantId(tenantId);
        if (request == null || request.startTime() == null || request.endTime() == null
                || !request.startTime().isBefore(request.endTime())) {
            throw new AppException(ErrorCode.INVALID_BOOKING_TIME, "Giờ bắt đầu phải sớm hơn giờ kết thúc");
        }

        Venue venue = venueRepository.findByIdAndTenantId(venueId, validTenantId)
                .orElseThrow(() -> new AppException(ErrorCode.VENUE_NOT_FOUND));

        Resource resource = resourceRepository.findByIdForUpdate(request.resourceId())
                .filter(r -> r.getVenueId().equals(venue.getId())
                        && r.getTenantId().equals(validTenantId)
                        && r.isActive())
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND));

        ResourceType resourceType = resourceTypeRepository.findById(resource.getResourceTypeId())
                .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_TYPE_NOT_FOUND));

        validateParticipants(request.participants(), resource.getCapacity());

        ZoneId venueZone = resolveZone(venue);
        LocalDate date = request.date();
        short dayOfWeek = (short) date.getDayOfWeek().getValue();

        VenueOpeningHours dayHours = openingHoursRepository
                .findAllByVenueIdAndTenantIdOrderByDayOfWeekAsc(venue.getId(), validTenantId)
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

        Instant now = Instant.now(clock);
        Instant startAt = ZonedDateTime.of(date, request.startTime(), venueZone).toInstant();
        Instant endAt = ZonedDateTime.of(date, request.endTime(), venueZone).toInstant();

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
        BookingPolicy policy = bookingPolicyRepository
                .findByVenueIdAndResourceTypeIdAndTenantId(venue.getId(), resourceType.getId(), validTenantId)
                .orElse(null);

        long priceTotal;
        long depositRequired;
        List<Map<String, Object>> breakdownMaps;
        boolean priceOverridden = request.overridePriceTotal() != null;

        if (priceOverridden) {
            priceTotal = request.overridePriceTotal();
            short depositPercent = policy == null ? 0 : policy.getDepositPercent();
            depositRequired = depositPercent <= 0
                    ? 0L
                    : BigDecimal.valueOf(priceTotal)
                            .multiply(BigDecimal.valueOf(depositPercent))
                            .divide(ONE_HUNDRED, 0, RoundingMode.HALF_UP)
                            .longValueExact();
            long durationMinutes = Duration.between(request.startTime(), request.endTime()).toMinutes();
            Map<String, Object> overrideRow = new LinkedHashMap<>();
            overrideRow.put("ruleId", null);
            overrideRow.put("ruleName", "Giá tùy chỉnh tại quầy");
            overrideRow.put("date", date.toString());
            overrideRow.put("startTime", request.startTime().toString());
            overrideRow.put("endTime", request.endTime().toString());
            overrideRow.put("durationMinutes", durationMinutes);
            overrideRow.put("pricePerHour", null);
            overrideRow.put("amount", priceTotal);
            breakdownMaps = List.of(overrideRow);
        } else {
            PriceCalculationResult priceResult = pricingCalculatorService.calculate(
                    resource,
                    date,
                    request.startTime(),
                    request.endTime(),
                    activeRules,
                    policy
            );
            priceTotal = priceResult.priceTotal();
            depositRequired = priceResult.depositRequired();
            breakdownMaps = toBreakdownMaps(priceResult.priceBreakdown());
        }

        String bookingCode = generateUniqueBookingCode();
        String manageTokenHash = HashUtils.sha256Hex(HashUtils.generateSecureToken());
        String guestEmail = normalizeEmailOrNull(request.guestEmail());

        Booking booking = Booking.builder()
                .tenantId(validTenantId)
                .venueId(venue.getId())
                .resourceId(resource.getId())
                .code(bookingCode)
                .status(BookingStatus.CONFIRMED)
                .source(BookingSource.STAFF)
                .startAt(startAt)
                .endAt(endAt)
                .guestName(trimToNull(request.guestName()))
                .guestPhone(trimToNull(request.guestPhone()))
                .guestEmail(guestEmail)
                .participants(request.participants())
                .purpose(trimToNull(request.purpose()))
                .note(trimToNull(request.note()))
                .priceTotal(priceTotal)
                .depositRequired(depositRequired)
                .priceBreakdown(breakdownMaps)
                .manageTokenHash(manageTokenHash)
                .confirmedAt(now)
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

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("code", saved.getCode());
        detail.put("source", BookingSource.STAFF.name());
        detail.put("priceTotal", saved.getPriceTotal());
        detail.put("priceOverridden", priceOverridden);

        bookingEventRepository.save(BookingEvent.builder()
                .tenantId(validTenantId)
                .bookingId(saved.getId())
                .eventType("BOOKING_CREATED_BY_STAFF")
                .fromStatus(null)
                .toStatus(BookingStatus.CONFIRMED.name())
                .actorType(toActorType(actorRole))
                .actorUserId(actorUserId)
                .detail(detail)
                .createdAt(now)
                .build());

        if (guestEmail != null) {
            enqueueOutboxEmail(
                    saved,
                    venue,
                    resource,
                    guestEmail,
                    "BOOKING_CONFIRMED",
                    String.format("[ĐặtChỗ] Xác nhận đặt chỗ %s tại %s", saved.getCode(), venue.getName()),
                    now
            );
        }

        return toBookingItem(
                saved,
                resource,
                resourceType,
                venueZone,
                BookingPaymentSummary.defaultFor(saved.getId(), saved.getPriceTotal()),
                loadCustomerFlagSummary(saved)
        );
    }

    @Transactional(readOnly = true)
    public ManageBookingItemResponse lookupByCode(UUID tenantId, String code) {
        UUID validTenantId = requireTenantId(tenantId);
        String normalizedCode = normalizeBookingCodeOrThrow(code);
        Booking booking = bookingRepository.findByCodeIgnoreCaseAndTenantId(normalizedCode, validTenantId)
                .orElseThrow(() -> new AppException(ErrorCode.BOOKING_NOT_FOUND));
        return toBookingItemWithContext(booking);
    }

    @Transactional
    public ManageBookingItemResponse checkInById(
            UUID tenantId,
            UUID actorUserId,
            UserRole actorRole,
            UUID bookingId
    ) {
        UUID validTenantId = requireTenantId(tenantId);
        Booking booking = bookingRepository.findByIdAndTenantIdForUpdate(bookingId, validTenantId)
                .orElseThrow(() -> new AppException(ErrorCode.BOOKING_NOT_FOUND));
        return performCheckIn(booking, actorUserId, actorRole);
    }

    @Transactional
    public ManageBookingItemResponse checkInByCode(
            UUID tenantId,
            UUID actorUserId,
            UserRole actorRole,
            String code
    ) {
        UUID validTenantId = requireTenantId(tenantId);
        String normalizedCode = normalizeBookingCodeOrThrow(code);
        Booking booking = bookingRepository.findByCodeIgnoreCaseAndTenantIdForUpdate(normalizedCode, validTenantId)
                .orElseThrow(() -> new AppException(ErrorCode.BOOKING_NOT_FOUND));
        return performCheckIn(booking, actorUserId, actorRole);
    }

    @Transactional
    public ManageBookingItemResponse completeBooking(
            UUID tenantId,
            UUID actorUserId,
            UserRole actorRole,
            UUID bookingId
    ) {
        UUID validTenantId = requireTenantId(tenantId);
        Booking booking = bookingRepository.findByIdAndTenantIdForUpdate(bookingId, validTenantId)
                .orElseThrow(() -> new AppException(ErrorCode.BOOKING_NOT_FOUND));

        if (booking.getStatus() != BookingStatus.CONFIRMED) {
            throw new AppException(
                    ErrorCode.INVALID_BOOKING_STATUS,
                    "Chỉ có thể hoàn thành đơn đặt chỗ đang ở trạng thái đã xác nhận"
            );
        }

        Instant now = Instant.now(clock);
        if (booking.getCheckedInAt() == null) {
            booking.setCheckedInAt(now);
        }
        booking.setStatus(BookingStatus.COMPLETED);
        Booking saved = bookingRepository.saveAndFlush(booking);

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("code", saved.getCode());
        detail.put("completedAt", now.toString());

        bookingEventRepository.save(BookingEvent.builder()
                .tenantId(validTenantId)
                .bookingId(saved.getId())
                .eventType("BOOKING_COMPLETED")
                .fromStatus(BookingStatus.CONFIRMED.name())
                .toStatus(BookingStatus.COMPLETED.name())
                .actorType(toActorType(actorRole))
                .actorUserId(actorUserId)
                .detail(detail)
                .createdAt(now)
                .build());

        return toBookingItemWithContext(saved);
    }

    @Transactional
    public ManageBookingItemResponse cancelBooking(
            UUID tenantId,
            UUID actorUserId,
            UserRole actorRole,
            UUID bookingId,
            ManageCancelBookingRequest request
    ) {
        UUID validTenantId = requireTenantId(tenantId);
        Booking booking = bookingRepository.findByIdAndTenantIdForUpdate(bookingId, validTenantId)
                .orElseThrow(() -> new AppException(ErrorCode.BOOKING_NOT_FOUND));

        if (booking.getStatus() == BookingStatus.CANCELLED) {
            throw new AppException(ErrorCode.BOOKING_ALREADY_CANCELLED);
        }
        if (booking.getStatus() != BookingStatus.HELD && booking.getStatus() != BookingStatus.CONFIRMED) {
            throw new AppException(
                    ErrorCode.INVALID_BOOKING_STATUS,
                    "Chỉ có thể hủy đơn đang giữ chỗ hoặc đã xác nhận"
            );
        }

        String fromStatus = booking.getStatus().name();
        String reason = request == null ? null : trimToNull(request.reason());
        Instant now = Instant.now(clock);

        booking.setStatus(BookingStatus.CANCELLED);
        booking.setCancelledAt(now);
        booking.setCancelledBy(CancelledBy.STAFF);
        booking.setCancelReason(reason);
        booking.setHoldTokenHash(null);
        booking.setHoldExpiresAt(null);

        Booking saved = bookingRepository.saveAndFlush(booking);

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("code", saved.getCode());
        detail.put("cancelledBy", CancelledBy.STAFF.name());
        detail.put("cancelledAt", now.toString());
        if (reason != null) {
            detail.put("reason", reason);
        }

        bookingEventRepository.save(BookingEvent.builder()
                .tenantId(validTenantId)
                .bookingId(saved.getId())
                .eventType("BOOKING_CANCELLED_BY_STAFF")
                .fromStatus(fromStatus)
                .toStatus(BookingStatus.CANCELLED.name())
                .actorType(toActorType(actorRole))
                .actorUserId(actorUserId)
                .detail(detail)
                .createdAt(now)
                .build());

        auditLogService.record(validTenantId, actorUserId, actorRole.name(),
                "BOOKING_CANCELLED_BY_STAFF", "BOOKING", saved.getId().toString(), detail);

        SingleBookingContext ctx = loadSingleBookingContext(saved);
        if (saved.getGuestEmail() != null && !saved.getGuestEmail().isBlank()) {
            enqueueOutboxEmail(
                    saved,
                    ctx.venue(),
                    ctx.resource(),
                    saved.getGuestEmail(),
                    "BOOKING_CANCELLED",
                    String.format("[ĐặtChỗ] Thông báo hủy đơn đặt chỗ %s tại %s", saved.getCode(), ctx.venue().getName()),
                    now
            );
        }

        return toBookingItem(
                saved,
                ctx.resource(),
                ctx.resourceType(),
                resolveZone(ctx.venue()),
                loadPaymentSummary(saved),
                loadCustomerFlagSummary(saved)
        );
    }

    @Transactional
    public ManageBookingItemResponse markNoShow(
            UUID tenantId,
            UUID actorUserId,
            UserRole actorRole,
            UUID bookingId,
            MarkNoShowRequest request
    ) {
        UUID validTenantId = requireTenantId(tenantId);
        Booking booking = bookingRepository.findByIdAndTenantIdForUpdate(bookingId, validTenantId)
                .orElseThrow(() -> new AppException(ErrorCode.BOOKING_NOT_FOUND));

        if (booking.getStatus() == BookingStatus.NO_SHOW) {
            throw new AppException(ErrorCode.INVALID_BOOKING_STATUS, "Đơn đặt chỗ đã được đánh dấu vắng mặt (NO_SHOW) trước đó");
        }
        if (booking.getStatus() != BookingStatus.CONFIRMED) {
            throw new AppException(
                    ErrorCode.INVALID_BOOKING_STATUS,
                    "Chỉ có thể đánh dấu vắng mặt cho đơn đang ở trạng thái đã xác nhận"
            );
        }
        if (booking.getCheckedInAt() != null) {
            throw new AppException(
                    ErrorCode.INVALID_BOOKING_STATUS,
                    "Khách đã check-in tại sân nên không thể đánh dấu vắng mặt"
            );
        }

        Instant now = Instant.now(clock);
        String reason = request == null ? null : trimToNull(request.reason());
        boolean shouldFlag = request == null || !Boolean.FALSE.equals(request.flagCustomer());

        booking.setStatus(BookingStatus.NO_SHOW);
        Booking saved = bookingRepository.saveAndFlush(booking);

        CustomerFlag recordedFlag = null;
        if (shouldFlag) {
            String email = saved.getGuestEmail();
            String phone = saved.getGuestPhone();
            if (saved.getCustomerUserId() != null && (trimToNull(email) == null || trimToNull(phone) == null)) {
                AppUser user = appUserRepository.findById(saved.getCustomerUserId()).orElse(null);
                if (user != null) {
                    if (trimToNull(email) == null) email = user.getEmail();
                    if (trimToNull(phone) == null) phone = user.getPhone();
                }
            }
            recordedFlag = customerFlagService.recordNoShow(
                    validTenantId,
                    actorUserId,
                    email,
                    phone,
                    request == null ? null : request.flagAction(),
                    reason
            );
        }

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("code", saved.getCode());
        detail.put("markedAt", now.toString());
        if (reason != null) {
            detail.put("reason", reason);
        }
        if (recordedFlag != null) {
            detail.put("customerFlagId", recordedFlag.getId().toString());
            detail.put("customerFlagAction", recordedFlag.getAction().name());
            detail.put("noShowCount", recordedFlag.getNoShowCount());
        }

        bookingEventRepository.save(BookingEvent.builder()
                .tenantId(validTenantId)
                .bookingId(saved.getId())
                .eventType("BOOKING_NO_SHOW")
                .fromStatus(BookingStatus.CONFIRMED.name())
                .toStatus(BookingStatus.NO_SHOW.name())
                .actorType(toActorType(actorRole))
                .actorUserId(actorUserId)
                .detail(detail)
                .createdAt(now)
                .build());

        auditLogService.record(validTenantId, actorUserId, actorRole.name(),
                "BOOKING_MARKED_NO_SHOW", "BOOKING", saved.getId().toString(), detail);

        SingleBookingContext ctx = loadSingleBookingContext(saved);
        CustomerFlagSummary flagSummary = recordedFlag != null
                ? CustomerFlagSummary.from(recordedFlag)
                : loadCustomerFlagSummary(saved);
        return toBookingItem(
                saved,
                ctx.resource(),
                ctx.resourceType(),
                resolveZone(ctx.venue()),
                loadPaymentSummary(saved),
                flagSummary
        );
    }

    private ManageBookingItemResponse performCheckIn(
            Booking booking,
            UUID actorUserId,
            UserRole actorRole
    ) {
        if (booking.getStatus() != BookingStatus.CONFIRMED) {
            throw new AppException(
                    ErrorCode.INVALID_BOOKING_STATUS,
                    "Chỉ có thể check-in đơn đặt chỗ đang ở trạng thái đã xác nhận"
            );
        }
        if (booking.getCheckedInAt() != null) {
            throw new AppException(ErrorCode.BOOKING_ALREADY_CHECKED_IN);
        }

        Instant now = Instant.now(clock);
        booking.setCheckedInAt(now);
        Booking saved = bookingRepository.saveAndFlush(booking);

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("code", saved.getCode());
        detail.put("checkedInAt", now.toString());

        bookingEventRepository.save(BookingEvent.builder()
                .tenantId(saved.getTenantId())
                .bookingId(saved.getId())
                .eventType("BOOKING_CHECKED_IN")
                .fromStatus(BookingStatus.CONFIRMED.name())
                .toStatus(BookingStatus.CONFIRMED.name())
                .actorType(toActorType(actorRole))
                .actorUserId(actorUserId)
                .detail(detail)
                .createdAt(now)
                .build());

        return toBookingItemWithContext(saved);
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

    private SingleBookingContext loadSingleBookingContext(Booking booking) {
        Venue venue = venueRepository.findById(booking.getVenueId())
                .orElseThrow(() -> new AppException(ErrorCode.VENUE_NOT_FOUND));
        Resource resource = resourceRepository.findById(booking.getResourceId()).orElse(null);
        ResourceType resourceType = resource == null
                ? null
                : resourceTypeRepository.findById(resource.getResourceTypeId()).orElse(null);
        return new SingleBookingContext(venue, resource, resourceType);
    }

    private ManageBookingItemResponse toBookingItemWithContext(Booking booking) {
        SingleBookingContext ctx = loadSingleBookingContext(booking);
        return toBookingItem(
                booking,
                ctx.resource(),
                ctx.resourceType(),
                resolveZone(ctx.venue()),
                loadPaymentSummary(booking),
                loadCustomerFlagSummary(booking)
        );
    }

    private CustomerFlagSummary loadCustomerFlagSummary(Booking booking) {
        CustomerFlagService.CustomerFlagEvaluation eval = customerFlagService.evaluateForTenant(
                booking.getTenantId(), booking.getGuestEmail(), booking.getGuestPhone()
        );
        return eval == null ? null : eval.matchedFlag().map(CustomerFlagSummary::from).orElse(null);
    }

    private BookingPaymentSummary loadPaymentSummary(Booking booking) {
        return bookingPaymentSummaryRepository.findByBookingId(booking.getId())
                .orElseGet(() -> BookingPaymentSummary.defaultFor(booking.getId(), booking.getPriceTotal()));
    }

    private ManageBookingItemResponse toBookingItem(
            Booking booking,
            Resource resource,
            ResourceType resourceType,
            ZoneId venueZone,
            BookingPaymentSummary paymentSummary,
            CustomerFlagSummary customerFlag
    ) {
        ZonedDateTime startZdt = booking.getStartAt().atZone(venueZone);
        ZonedDateTime endZdt = booking.getEndAt().atZone(venueZone);
        long durationMinutes = Duration.between(booking.getStartAt(), booking.getEndAt()).toMinutes();

        return new ManageBookingItemResponse(
                booking.getId(),
                booking.getCode(),
                booking.getStatus(),
                booking.getSource(),
                booking.getVenueId(),
                booking.getResourceId(),
                resource == null ? null : resource.getName(),
                resourceType == null ? null : resourceType.getName(),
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
                customerFlag,
                booking.getHoldExpiresAt(),
                booking.getConfirmedAt(),
                booking.getCheckedInAt(),
                booking.getCancelledAt(),
                booking.getCancelledBy(),
                booking.getCancelReason(),
                booking.getVersion(),
                booking.getCreatedAt()
        );
    }

    private void enqueueOutboxEmail(
            Booking booking,
            Venue venue,
            Resource resource,
            String toEmail,
            String template,
            String subject,
            Instant now
    ) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("bookingId", booking.getId().toString());
        payload.put("code", booking.getCode());
        payload.put("venueName", venue.getName());
        payload.put("resourceName", resource == null ? "" : resource.getName());
        payload.put("startAt", booking.getStartAt().toString());
        payload.put("endAt", booking.getEndAt().toString());
        payload.put("priceTotal", booking.getPriceTotal());
        payload.put("depositRequired", booking.getDepositRequired());
        if (booking.getCancelReason() != null) {
            payload.put("cancelReason", booking.getCancelReason());
        }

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

    private BookingActorType toActorType(UserRole role) {
        return role == UserRole.OWNER ? BookingActorType.OWNER : BookingActorType.STAFF;
    }

    private UUID requireTenantId(UUID tenantId) {
        if (tenantId == null) {
            throw new AppException(ErrorCode.FORBIDDEN, "Tài khoản chưa thuộc tổ chức/tenant nào");
        }
        return tenantId;
    }

    private String normalizeBookingCodeOrThrow(String rawCode) {
        String trimmed = trimToNull(rawCode);
        if (trimmed == null) {
            throw new AppException(ErrorCode.VALIDATION_ERROR, "Mã đặt chỗ không được để trống");
        }
        return trimmed.toUpperCase(Locale.ROOT);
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

    private record SingleBookingContext(
            Venue venue,
            Resource resource,
            ResourceType resourceType
    ) {
    }
}
