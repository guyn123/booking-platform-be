package com.example.booking.report.service;

import com.example.booking.booking.entity.Booking;
import com.example.booking.booking.entity.enums.BookingSource;
import com.example.booking.booking.entity.enums.BookingStatus;
import com.example.booking.booking.repository.BookingRepository;
import com.example.booking.common.exception.AppException;
import com.example.booking.common.exception.ErrorCode;
import com.example.booking.payment.dto.BookingPaymentSummary;
import com.example.booking.payment.entity.Payment;
import com.example.booking.payment.entity.enums.PaymentKind;
import com.example.booking.payment.entity.enums.PaymentMethod;
import com.example.booking.payment.entity.enums.PaymentStatus;
import com.example.booking.payment.repository.BookingPaymentSummaryRepository;
import com.example.booking.payment.repository.PaymentRepository;
import com.example.booking.report.dto.*;
import com.example.booking.resource.dto.TenantResourceUsageResponse;
import com.example.booking.resource.entity.Resource;
import com.example.booking.resource.entity.ResourceType;
import com.example.booking.resource.repository.ResourceRepository;
import com.example.booking.resource.repository.ResourceTypeRepository;
import com.example.booking.resource.repository.TenantResourceUsageRepository;
import com.example.booking.resource.repository.TenantResourceUsageRepository.TenantResourceUsage;
import com.example.booking.tenant.entity.Plan;
import com.example.booking.tenant.repository.PlanRepository;
import com.example.booking.venue.entity.Venue;
import com.example.booking.venue.entity.VenueOpeningHours;
import com.example.booking.venue.repository.VenueOpeningHoursRepository;
import com.example.booking.venue.repository.VenueRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Nghiệp vụ báo cáo doanh thu, tỷ lệ lấp đầy sân và kiểm tra quyền {@code has_reports}
 * theo gói dịch vụ từ View {@code v_tenant_resource_usage} và {@code v_booking_payment}.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class OwnerReportService {

    private static final ZoneId DEFAULT_ZONE = ZoneId.of(Venue.DEFAULT_TIMEZONE);
    private static final long MAX_REPORT_RANGE_DAYS = 366L;

    private final TenantResourceUsageRepository tenantResourceUsageRepository;
    private final PlanRepository planRepository;
    private final VenueRepository venueRepository;
    private final VenueOpeningHoursRepository openingHoursRepository;
    private final ResourceRepository resourceRepository;
    private final ResourceTypeRepository resourceTypeRepository;
    private final BookingRepository bookingRepository;
    private final BookingPaymentSummaryRepository bookingPaymentSummaryRepository;
    private final PaymentRepository paymentRepository;
    private final Clock clock;

    public OwnerPlanOverviewResponse getPlanOverview(UUID tenantId) {
        UUID validTenantId = requireTenantId(tenantId);
        TenantResourceUsage usage = tenantResourceUsageRepository.findByTenantId(validTenantId)
                .orElseThrow(() -> new AppException(ErrorCode.TENANT_NOT_FOUND));

        Plan currentPlan = planRepository.findById(usage.planCode())
                .orElseGet(() -> Plan.builder()
                        .code(usage.planCode())
                        .name(usage.planCode())
                        .maxResources(usage.maxResources())
                        .hasReports(usage.hasReports())
                        .priceVndPerMonth(0L)
                        .active(true)
                        .build());

        List<PlanCatalogItemResponse> availablePlans = planRepository
                .findAllByActiveTrueOrderByPriceVndPerMonthAscNameAsc()
                .stream()
                .map(PlanCatalogItemResponse::from)
                .toList();

        return new OwnerPlanOverviewResponse(
                PlanCatalogItemResponse.from(currentPlan),
                TenantResourceUsageResponse.from(usage),
                availablePlans
        );
    }

    public OwnerReportOverviewResponse getReportOverview(
            UUID tenantId,
            LocalDate rawFrom,
            LocalDate rawTo,
            UUID venueId
    ) {
        UUID validTenantId = requireTenantId(tenantId);
        TenantResourceUsage usage = tenantResourceUsageRepository.findByTenantId(validTenantId)
                .orElseThrow(() -> new AppException(ErrorCode.TENANT_NOT_FOUND));

        if (!usage.hasReports()) {
            throw new AppException(ErrorCode.REPORTS_NOT_INCLUDED_IN_PLAN);
        }

        List<Venue> targetVenues;
        String scopeLabel;
        if (venueId != null) {
            Venue venue = venueRepository.findByIdAndTenantId(venueId, validTenantId)
                    .orElseThrow(() -> new AppException(ErrorCode.VENUE_NOT_FOUND));
            targetVenues = List.of(venue);
            scopeLabel = venue.getName();
        } else {
            targetVenues = venueRepository.findAllByTenantIdOrderByCreatedAtAsc(validTenantId);
            scopeLabel = "Tất cả cơ sở (" + targetVenues.size() + ")";
        }

        ZoneId reportZone = targetVenues.isEmpty() ? DEFAULT_ZONE : resolveZone(targetVenues.get(0));
        LocalDate today = Instant.now(clock).atZone(reportZone).toLocalDate();
        LocalDate toDate = rawTo != null ? rawTo : today;
        LocalDate fromDate = rawFrom != null ? rawFrom : toDate.minusDays(29);

        if (fromDate.isAfter(toDate)) {
            throw new AppException(ErrorCode.VALIDATION_ERROR, "Ngày bắt đầu không được sau ngày kết thúc");
        }
        long spanDays = ChronoUnit.DAYS.between(fromDate, toDate) + 1;
        if (spanDays > MAX_REPORT_RANGE_DAYS) {
            throw new AppException(
                    ErrorCode.VALIDATION_ERROR,
                    "Khoảng thời gian báo cáo tối đa là " + MAX_REPORT_RANGE_DAYS + " ngày"
            );
        }

        if (targetVenues.isEmpty()) {
            return buildEmptyReport(fromDate, toDate, venueId, scopeLabel, usage);
        }

        List<UUID> venueIds = targetVenues.stream().map(Venue::getId).toList();
        Map<UUID, Venue> venuesById = targetVenues.stream()
                .collect(Collectors.toMap(Venue::getId, Function.identity()));

        // Zero-N+1 batch loading
        List<Resource> resources = resourceRepository
                .findAllByVenueIdInAndTenantIdOrderBySortOrderAscNameAsc(venueIds, validTenantId);
        Map<UUID, List<Resource>> resourcesByVenueId = resources.stream()
                .collect(Collectors.groupingBy(Resource::getVenueId, LinkedHashMap::new, Collectors.toList()));

        Set<UUID> typeIds = resources.stream().map(Resource::getResourceTypeId).collect(Collectors.toSet());
        Map<UUID, ResourceType> typesById = typeIds.isEmpty()
                ? Map.of()
                : resourceTypeRepository.findAllByIdIn(typeIds).stream()
                        .collect(Collectors.toMap(ResourceType::getId, Function.identity()));

        Map<UUID, Map<Short, VenueOpeningHours>> openingByVenueAndDow = new HashMap<>();
        int minOpenHour = 23;
        int maxCloseHour = 6;
        boolean foundOpeningHours = false;
        for (VenueOpeningHours oh : openingHoursRepository.findAllByVenueIdInOrderByDayOfWeekAsc(venueIds)) {
            openingByVenueAndDow
                    .computeIfAbsent(oh.getVenueId(), k -> new HashMap<>())
                    .put(oh.getDayOfWeek(), oh);
            if (oh.getOpenTime() != null && oh.getCloseTime() != null && oh.getOpenTime().isBefore(oh.getCloseTime())) {
                foundOpeningHours = true;
                minOpenHour = Math.min(minOpenHour, oh.getOpenTime().getHour());
                int closeHour = oh.getCloseTime().getMinute() > 0
                        ? oh.getCloseTime().getHour()
                        : Math.max(0, oh.getCloseTime().getHour() - 1);
                maxCloseHour = Math.max(maxCloseHour, closeHour);
            }
        }
        if (!foundOpeningHours) {
            minOpenHour = 6;
            maxCloseHour = 22;
        }

        // Initialize continuous daily & resource accumulators
        Map<LocalDate, DailyAcc> dailyMap = new LinkedHashMap<>();
        for (LocalDate d = fromDate; !d.isAfter(toDate); d = d.plusDays(1)) {
            dailyMap.put(d, new DailyAcc(d));
        }

        Map<UUID, ResourceAcc> resourceMap = new LinkedHashMap<>();
        for (Resource res : resources) {
            Venue venue = venuesById.get(res.getVenueId());
            ResourceType rt = typesById.get(res.getResourceTypeId());
            resourceMap.put(res.getId(), new ResourceAcc(
                    res.getId(),
                    res.getName(),
                    rt == null ? null : rt.getName(),
                    res.getVenueId(),
                    venue == null ? "" : venue.getName(),
                    res.isActive()
            ));
        }

        // Compute opening capacity minutes per day & per active resource
        long totalAvailableMinutes = 0L;
        for (LocalDate d = fromDate; !d.isAfter(toDate); d = d.plusDays(1)) {
            short dow = (short) d.getDayOfWeek().getValue();
            DailyAcc dayAcc = dailyMap.get(d);

            for (Venue venue : targetVenues) {
                VenueOpeningHours oh = openingByVenueAndDow
                        .getOrDefault(venue.getId(), Map.of())
                        .get(dow);
                if (oh == null || oh.getOpenTime() == null || oh.getCloseTime() == null
                        || !oh.getOpenTime().isBefore(oh.getCloseTime())) {
                    continue;
                }
                long openMinutes = Duration.between(oh.getOpenTime(), oh.getCloseTime()).toMinutes();
                for (Resource res : resourcesByVenueId.getOrDefault(venue.getId(), List.of())) {
                    if (!res.isActive()) {
                        continue;
                    }
                    totalAvailableMinutes += openMinutes;
                    dayAcc.availableMinutes += openMinutes;
                    ResourceAcc resAcc = resourceMap.get(res.getId());
                    if (resAcc != null) {
                        resAcc.availableMinutes += openMinutes;
                    }
                }
            }
        }

        // Fetch bookings in wide UTC window then filter accurately by venue local date
        Instant rangeStart = fromDate.minusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant rangeEnd = toDate.plusDays(2).atStartOfDay(ZoneOffset.UTC).toInstant();

        List<Booking> rawBookings = bookingRepository.findReportBookingsForVenues(
                validTenantId, venueIds, rangeStart, rangeEnd
        );

        List<Booking> inRangeBookings = new ArrayList<>();
        Map<UUID, ZonedDateTime> startZdtByBookingId = new HashMap<>();
        for (Booking booking : rawBookings) {
            if (booking.getStatus() == BookingStatus.CANCELLED && booking.getConfirmedAt() == null) {
                continue;
            }
            Venue venue = venuesById.get(booking.getVenueId());
            ZoneId venueZone = venue == null ? reportZone : resolveZone(venue);
            ZonedDateTime startZdt = booking.getStartAt().atZone(venueZone);
            LocalDate localDate = startZdt.toLocalDate();
            if (localDate.isBefore(fromDate) || localDate.isAfter(toDate)) {
                continue;
            }
            inRangeBookings.add(booking);
            startZdtByBookingId.put(booking.getId(), startZdt);
        }

        List<UUID> bookingIds = inRangeBookings.stream().map(Booking::getId).toList();
        Map<UUID, BookingPaymentSummary> paymentSummaries = bookingIds.isEmpty()
                ? Map.of()
                : bookingPaymentSummaryRepository.findByBookingIds(bookingIds);
        List<Payment> succeededPayments = bookingIds.isEmpty()
                ? List.of()
                : paymentRepository.findAllByBookingIdInAndStatus(bookingIds, PaymentStatus.SUCCEEDED);

        // Payment method breakdown & refund totals (preserve canonical UI display order: VIETQR, CASH, VNPAY)
        Map<PaymentMethod, MethodAcc> methodAccMap = new LinkedHashMap<>();
        for (PaymentMethod pm : List.of(PaymentMethod.VIETQR, PaymentMethod.CASH, PaymentMethod.VNPAY)) {
            methodAccMap.put(pm, new MethodAcc(pm, labelForMethod(pm)));
        }

        long refundedAmount = 0L;
        for (Payment p : succeededPayments) {
            MethodAcc mAcc = methodAccMap.computeIfAbsent(
                    p.getMethod(), pm -> new MethodAcc(pm, labelForMethod(pm))
            );
            mAcc.transactionCount++;
            if (p.getKind() == PaymentKind.REFUND) {
                mAcc.netAmount -= p.getAmount();
                refundedAmount += p.getAmount();
            } else {
                mAcc.netAmount += p.getAmount();
            }
        }

        // Aggregate bookings across KPI, daily series, resource rows, and peak hours
        long totalBookings = 0L;
        long confirmedCount = 0L;
        long completedCount = 0L;
        long cancelledCount = 0L;
        long noShowCount = 0L;
        long onlineBookings = 0L;
        long staffBookings = 0L;
        long grossBookingValue = 0L;
        long netRevenueCollected = 0L;
        long outstandingBalance = 0L;
        long totalBookedMinutes = 0L;

        long[] hourlyCount = new long[24];
        long[] hourlyGross = new long[24];

        for (Booking booking : inRangeBookings) {
            ZonedDateTime startZdt = startZdtByBookingId.get(booking.getId());
            LocalDate localDate = startZdt.toLocalDate();
            DailyAcc dayAcc = dailyMap.get(localDate);
            ResourceAcc resAcc = resourceMap.get(booking.getResourceId());

            BookingPaymentSummary paySummary = paymentSummaries.get(booking.getId());
            long netPaid = paySummary == null ? 0L : paySummary.netPaid();
            long durationMin = Math.max(0L, Duration.between(booking.getStartAt(), booking.getEndAt()).toMinutes());

            totalBookings++;
            netRevenueCollected += netPaid;

            if (booking.getSource() == BookingSource.STAFF) {
                staffBookings++;
                if (dayAcc != null) dayAcc.staffCount++;
            } else {
                onlineBookings++;
                if (dayAcc != null) dayAcc.onlineCount++;
            }

            if (dayAcc != null) {
                dayAcc.bookingCount++;
                dayAcc.netRevenueCollected += netPaid;
            }
            if (resAcc != null) {
                resAcc.bookingCount++;
                resAcc.netRevenueCollected += netPaid;
            }

            switch (booking.getStatus()) {
                case CONFIRMED -> {
                    confirmedCount++;
                    grossBookingValue += booking.getPriceTotal();
                    outstandingBalance += Math.max(0L, booking.getPriceTotal() - netPaid);
                    totalBookedMinutes += durationMin;
                    if (dayAcc != null) {
                        dayAcc.grossBookingValue += booking.getPriceTotal();
                        dayAcc.bookedMinutes += durationMin;
                    }
                    if (resAcc != null) {
                        resAcc.grossBookingValue += booking.getPriceTotal();
                        resAcc.bookedMinutes += durationMin;
                    }
                    int hour = startZdt.getHour();
                    hourlyCount[hour]++;
                    hourlyGross[hour] += booking.getPriceTotal();
                    minOpenHour = Math.min(minOpenHour, hour);
                    maxCloseHour = Math.max(maxCloseHour, hour);
                }
                case COMPLETED -> {
                    completedCount++;
                    grossBookingValue += booking.getPriceTotal();
                    outstandingBalance += Math.max(0L, booking.getPriceTotal() - netPaid);
                    totalBookedMinutes += durationMin;
                    if (dayAcc != null) {
                        dayAcc.grossBookingValue += booking.getPriceTotal();
                        dayAcc.bookedMinutes += durationMin;
                    }
                    if (resAcc != null) {
                        resAcc.completedCount++;
                        resAcc.grossBookingValue += booking.getPriceTotal();
                        resAcc.bookedMinutes += durationMin;
                    }
                    int hour = startZdt.getHour();
                    hourlyCount[hour]++;
                    hourlyGross[hour] += booking.getPriceTotal();
                    minOpenHour = Math.min(minOpenHour, hour);
                    maxCloseHour = Math.max(maxCloseHour, hour);
                }
                case NO_SHOW -> {
                    noShowCount++;
                    grossBookingValue += booking.getPriceTotal();
                    totalBookedMinutes += durationMin;
                    if (dayAcc != null) {
                        dayAcc.noShowCount++;
                        dayAcc.grossBookingValue += booking.getPriceTotal();
                        dayAcc.bookedMinutes += durationMin;
                    }
                    if (resAcc != null) {
                        resAcc.noShowCount++;
                        resAcc.grossBookingValue += booking.getPriceTotal();
                        resAcc.bookedMinutes += durationMin;
                    }
                    int hour = startZdt.getHour();
                    hourlyCount[hour]++;
                    hourlyGross[hour] += booking.getPriceTotal();
                }
                case CANCELLED -> {
                    cancelledCount++;
                    if (dayAcc != null) dayAcc.cancelledCount++;
                    if (resAcc != null) resAcc.cancelledCount++;
                }
                default -> {
                    // HELD and EXPIRED are already excluded by query
                }
            }
        }

        double cancellationRate = toPercent(cancelledCount, totalBookings);
        double noShowRate = toPercent(noShowCount, totalBookings);
        double occupancyRate = toOccupancyPercent(totalBookedMinutes, totalAvailableMinutes);

        ReportKpiSummary summary = new ReportKpiSummary(
                totalBookings,
                confirmedCount,
                completedCount,
                cancelledCount,
                noShowCount,
                onlineBookings,
                staffBookings,
                cancellationRate,
                noShowRate,
                grossBookingValue,
                netRevenueCollected,
                outstandingBalance,
                refundedAmount,
                totalBookedMinutes,
                totalAvailableMinutes,
                occupancyRate
        );

        List<RevenueByMethodItem> revenueByMethod = methodAccMap.values().stream()
                .map(m -> new RevenueByMethodItem(m.method, m.label, m.netAmount, m.transactionCount))
                .toList();

        List<DailyReportPoint> dailySeries = dailyMap.values().stream()
                .map(d -> new DailyReportPoint(
                        d.date,
                        d.bookingCount,
                        d.onlineCount,
                        d.staffCount,
                        d.cancelledCount,
                        d.noShowCount,
                        d.grossBookingValue,
                        d.netRevenueCollected,
                        d.bookedMinutes,
                        d.availableMinutes,
                        toOccupancyPercent(d.bookedMinutes, d.availableMinutes)
                ))
                .toList();

        List<ResourceReportRow> resourceBreakdown = resourceMap.values().stream()
                .filter(r -> r.active || r.bookingCount > 0)
                .map(r -> new ResourceReportRow(
                        r.resourceId,
                        r.resourceName,
                        r.resourceTypeName,
                        r.venueId,
                        r.venueName,
                        r.active,
                        r.bookingCount,
                        r.completedCount,
                        r.cancelledCount,
                        r.noShowCount,
                        r.grossBookingValue,
                        r.netRevenueCollected,
                        r.bookedMinutes,
                        r.availableMinutes,
                        toOccupancyPercent(r.bookedMinutes, r.availableMinutes)
                ))
                .sorted(Comparator
                        .comparingLong(ResourceReportRow::netRevenueCollected).reversed()
                        .thenComparing(Comparator.comparingLong(ResourceReportRow::bookedMinutes).reversed())
                        .thenComparing(ResourceReportRow::resourceName))
                .toList();

        int startHour = Math.max(0, Math.min(minOpenHour, maxCloseHour));
        int endHour = Math.min(23, Math.max(minOpenHour, maxCloseHour));
        List<HourlyDemandPoint> peakHours = new ArrayList<>();
        for (int h = startHour; h <= endHour; h++) {
            peakHours.add(new HourlyDemandPoint(
                    h,
                    String.format("%02d:00", h),
                    hourlyCount[h],
                    hourlyGross[h]
            ));
        }

        return new OwnerReportOverviewResponse(
                fromDate,
                toDate,
                venueId,
                scopeLabel,
                TenantResourceUsageResponse.from(usage),
                summary,
                revenueByMethod,
                dailySeries,
                resourceBreakdown,
                peakHours
        );
    }

    private OwnerReportOverviewResponse buildEmptyReport(
            LocalDate fromDate,
            LocalDate toDate,
            UUID venueId,
            String scopeLabel,
            TenantResourceUsage usage
    ) {
        List<DailyReportPoint> daily = new ArrayList<>();
        for (LocalDate d = fromDate; !d.isAfter(toDate); d = d.plusDays(1)) {
            daily.add(new DailyReportPoint(d, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0.0));
        }
        List<RevenueByMethodItem> methods = List.of(
                new RevenueByMethodItem(PaymentMethod.VIETQR, labelForMethod(PaymentMethod.VIETQR), 0, 0),
                new RevenueByMethodItem(PaymentMethod.CASH, labelForMethod(PaymentMethod.CASH), 0, 0),
                new RevenueByMethodItem(PaymentMethod.VNPAY, labelForMethod(PaymentMethod.VNPAY), 0, 0)
        );
        return new OwnerReportOverviewResponse(
                fromDate,
                toDate,
                venueId,
                scopeLabel,
                TenantResourceUsageResponse.from(usage),
                new ReportKpiSummary(0, 0, 0, 0, 0, 0, 0, 0.0, 0.0, 0, 0, 0, 0, 0, 0, 0.0),
                methods,
                daily,
                List.of(),
                List.of()
        );
    }

    private static double toPercent(long part, long total) {
        if (total <= 0) {
            return 0.0;
        }
        return Math.round((part * 1000.0) / total) / 10.0;
    }

    private static double toOccupancyPercent(long bookedMinutes, long availableMinutes) {
        if (availableMinutes <= 0) {
            return 0.0;
        }
        double pct = Math.round((bookedMinutes * 1000.0) / availableMinutes) / 10.0;
        return Math.min(100.0, Math.max(0.0, pct));
    }

    private static String labelForMethod(PaymentMethod method) {
        return switch (method) {
            case VIETQR -> "VietQR / Chuyển khoản";
            case CASH -> "Tiền mặt tại quầy";
            case VNPAY -> "Cổng VNPay";
        };
    }

    private static UUID requireTenantId(UUID tenantId) {
        if (tenantId == null) {
            throw new AppException(ErrorCode.FORBIDDEN, "Tài khoản chưa thuộc tổ chức/tenant nào");
        }
        return tenantId;
    }

    private static ZoneId resolveZone(Venue venue) {
        String tz = venue.getTimezone();
        if (tz == null || tz.isBlank()) {
            return DEFAULT_ZONE;
        }
        try {
            return ZoneId.of(tz);
        } catch (DateTimeException ex) {
            return DEFAULT_ZONE;
        }
    }

    private static final class DailyAcc {
        final LocalDate date;
        long bookingCount;
        long onlineCount;
        long staffCount;
        long cancelledCount;
        long noShowCount;
        long grossBookingValue;
        long netRevenueCollected;
        long bookedMinutes;
        long availableMinutes;

        DailyAcc(LocalDate date) {
            this.date = date;
        }
    }

    private static final class ResourceAcc {
        final UUID resourceId;
        final String resourceName;
        final String resourceTypeName;
        final UUID venueId;
        final String venueName;
        final boolean active;
        long bookingCount;
        long completedCount;
        long cancelledCount;
        long noShowCount;
        long grossBookingValue;
        long netRevenueCollected;
        long bookedMinutes;
        long availableMinutes;

        ResourceAcc(
                UUID resourceId,
                String resourceName,
                String resourceTypeName,
                UUID venueId,
                String venueName,
                boolean active
        ) {
            this.resourceId = resourceId;
            this.resourceName = resourceName;
            this.resourceTypeName = resourceTypeName;
            this.venueId = venueId;
            this.venueName = venueName;
            this.active = active;
        }
    }

    private static final class MethodAcc {
        final PaymentMethod method;
        final String label;
        long netAmount;
        long transactionCount;

        MethodAcc(PaymentMethod method, String label) {
            this.method = method;
            this.label = label;
        }
    }
}
