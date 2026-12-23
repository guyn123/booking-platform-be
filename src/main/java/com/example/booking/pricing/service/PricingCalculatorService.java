package com.example.booking.pricing.service;

import com.example.booking.common.exception.AppException;
import com.example.booking.common.exception.ErrorCode;
import com.example.booking.policy.entity.BookingPolicy;
import com.example.booking.pricing.dto.PriceBreakdownItem;
import com.example.booking.pricing.dto.PriceCalculationResult;
import com.example.booking.pricing.entity.PricingRule;
import com.example.booking.resource.entity.Resource;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.util.*;

/**
 * Engine tính tổng tiền ({@code price_total}), tiền đặt cọc ({@code deposit_required})
 * và chi tiết tách giá ({@code price_breakdown}) cho một lượt đặt chỗ.
 *
 * Thứ tự ưu tiên chọn quy tắc cho từng phân đoạn thời gian:
 * 1. Mức độ cụ thể của phạm vi: Tài nguyên cụ thể ({@code resourceId}) > Loại tài nguyên ({@code resourceTypeId}) > Mặc định cơ sở.
 * 2. Độ ưu tiên ({@code priority}) cao hơn.
 * 3. Quy tắc tạo mới hơn / ID nhỏ hơn (ổn định, xác định).
 */
@Service
public class PricingCalculatorService {

    private static final BigDecimal MINUTES_PER_HOUR = BigDecimal.valueOf(60);
    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);

    public PriceCalculationResult calculate(
            Resource resource,
            LocalDate date,
            LocalTime startTime,
            LocalTime endTime,
            List<PricingRule> candidateRules,
            BookingPolicy policy
    ) {
        if (resource == null || date == null || startTime == null || endTime == null) {
            throw new AppException(ErrorCode.INVALID_PRICING_RULE, "Thiếu thông tin thời gian hoặc tài nguyên để tính giá");
        }
        if (!startTime.isBefore(endTime)) {
            throw new AppException(ErrorCode.INVALID_PRICING_RULE, "Giờ bắt đầu phải sớm hơn giờ kết thúc");
        }

        List<PriceBreakdownItem> breakdown = calculateSingleDayBreakdown(
                resource, date, startTime, endTime, candidateRules == null ? List.of() : candidateRules
        );

        return summarize(breakdown, policy);
    }

    public PriceCalculationResult calculate(
            Resource resource,
            Instant startAt,
            Instant endAt,
            ZoneId venueZone,
            List<PricingRule> candidateRules,
            BookingPolicy policy
    ) {
        if (resource == null || startAt == null || endAt == null || venueZone == null) {
            throw new AppException(ErrorCode.INVALID_PRICING_RULE, "Thiếu thông tin thời gian hoặc múi giờ để tính giá");
        }
        if (!endAt.isAfter(startAt)) {
            throw new AppException(ErrorCode.INVALID_PRICING_RULE, "Thời điểm kết thúc phải sau thời điểm bắt đầu");
        }

        ZonedDateTime startZdt = startAt.atZone(venueZone);
        ZonedDateTime endZdt = endAt.atZone(venueZone);
        List<PricingRule> safeRules = candidateRules == null ? List.of() : candidateRules;

        if (startZdt.toLocalDate().equals(endZdt.toLocalDate())) {
            return calculate(
                    resource,
                    startZdt.toLocalDate(),
                    startZdt.toLocalTime(),
                    endZdt.toLocalTime(),
                    safeRules,
                    policy
            );
        }

        List<PriceBreakdownItem> allSegments = new ArrayList<>();
        LocalDate currentDate = startZdt.toLocalDate();
        LocalDate endDate = endZdt.toLocalDate();

        while (!currentDate.isAfter(endDate)) {
            LocalTime segStart = currentDate.equals(startZdt.toLocalDate())
                    ? startZdt.toLocalTime()
                    : LocalTime.MIN;
            LocalTime segEnd = currentDate.equals(endDate)
                    ? endZdt.toLocalTime()
                    : LocalTime.of(23, 59);

            if (segStart.isBefore(segEnd)) {
                allSegments.addAll(calculateSingleDayBreakdown(resource, currentDate, segStart, segEnd, safeRules));
            }
            currentDate = currentDate.plusDays(1);
        }

        return summarize(allSegments, policy);
    }

    private List<PriceBreakdownItem> calculateSingleDayBreakdown(
            Resource resource,
            LocalDate date,
            LocalTime startTime,
            LocalTime endTime,
            List<PricingRule> allRules
    ) {
        short dayOfWeek = (short) date.getDayOfWeek().getValue();

        List<PricingRule> applicable = allRules.stream()
                .filter(PricingRule::isActive)
                .filter(rule -> scopeRank(rule, resource) > 0)
                .filter(rule -> rule.getDaysOfWeek() != null && rule.getDaysOfWeek().contains(dayOfWeek))
                .filter(rule -> isValidOnDate(rule, date))
                .filter(rule -> rule.getStartTime().isBefore(endTime) && rule.getEndTime().isAfter(startTime))
                .toList();

        TreeSet<LocalTime> boundaries = new TreeSet<>();
        boundaries.add(startTime);
        boundaries.add(endTime);
        for (PricingRule rule : applicable) {
            LocalTime clippedStart = rule.getStartTime().isBefore(startTime) ? startTime : rule.getStartTime();
            LocalTime clippedEnd = rule.getEndTime().isAfter(endTime) ? endTime : rule.getEndTime();
            boundaries.add(clippedStart);
            boundaries.add(clippedEnd);
        }

        List<LocalTime> sortedPoints = new ArrayList<>(boundaries);
        List<RawSegment> rawSegments = new ArrayList<>();

        for (int i = 0; i < sortedPoints.size() - 1; i++) {
            LocalTime segStart = sortedPoints.get(i);
            LocalTime segEnd = sortedPoints.get(i + 1);
            if (!segStart.isBefore(segEnd)) {
                continue;
            }

            PricingRule winner = applicable.stream()
                    .filter(rule -> !rule.getStartTime().isAfter(segStart) && !rule.getEndTime().isBefore(segEnd))
                    .max(ruleComparator(resource))
                    .orElseThrow(() -> new AppException(
                            ErrorCode.PRICING_RULE_NOT_FOUND,
                            String.format("Chưa cấu hình bảng giá cho khung giờ %s – %s ngày %s", segStart, segEnd, date)
                    ));

            if (!rawSegments.isEmpty()) {
                RawSegment prev = rawSegments.get(rawSegments.size() - 1);
                if (Objects.equals(prev.rule().getId(), winner.getId()) && prev.endTime().equals(segStart)) {
                    rawSegments.set(rawSegments.size() - 1, new RawSegment(prev.rule(), prev.startTime(), segEnd));
                    continue;
                }
            }
            rawSegments.add(new RawSegment(winner, segStart, segEnd));
        }

        List<PriceBreakdownItem> items = new ArrayList<>(rawSegments.size());
        for (RawSegment segment : rawSegments) {
            long durationMinutes = Duration.between(segment.startTime(), segment.endTime()).toMinutes();
            long amount = calculateProportionalAmount(segment.rule().getPricePerHour(), durationMinutes);
            items.add(new PriceBreakdownItem(
                    segment.rule().getId(),
                    segment.rule().getName(),
                    date,
                    segment.startTime(),
                    segment.endTime(),
                    durationMinutes,
                    segment.rule().getPricePerHour(),
                    amount
            ));
        }
        return items;
    }

    private PriceCalculationResult summarize(List<PriceBreakdownItem> breakdown, BookingPolicy policy) {
        long totalDurationMinutes = breakdown.stream().mapToLong(PriceBreakdownItem::durationMinutes).sum();
        long priceTotal = breakdown.stream().mapToLong(PriceBreakdownItem::amount).sum();
        short depositPercent = policy == null ? 0 : policy.getDepositPercent();
        long depositRequired = depositPercent <= 0
                ? 0L
                : BigDecimal.valueOf(priceTotal)
                        .multiply(BigDecimal.valueOf(depositPercent))
                        .divide(ONE_HUNDRED, 0, RoundingMode.HALF_UP)
                        .longValueExact();

        return new PriceCalculationResult(
                priceTotal,
                depositRequired,
                depositPercent,
                totalDurationMinutes,
                breakdown
        );
    }

    private long calculateProportionalAmount(long pricePerHour, long durationMinutes) {
        return BigDecimal.valueOf(pricePerHour)
                .multiply(BigDecimal.valueOf(durationMinutes))
                .divide(MINUTES_PER_HOUR, 0, RoundingMode.HALF_UP)
                .longValueExact();
    }

    private int scopeRank(PricingRule rule, Resource resource) {
        if (rule.getResourceId() != null) {
            return rule.getResourceId().equals(resource.getId()) ? 3 : 0;
        }
        if (rule.getResourceTypeId() != null) {
            return rule.getResourceTypeId().equals(resource.getResourceTypeId()) ? 2 : 0;
        }
        return 1;
    }

    private boolean isValidOnDate(PricingRule rule, LocalDate date) {
        if (rule.getValidFrom() != null && date.isBefore(rule.getValidFrom())) {
            return false;
        }
        return rule.getValidTo() == null || !date.isAfter(rule.getValidTo());
    }

    private Comparator<PricingRule> ruleComparator(Resource resource) {
        return Comparator
                .comparingInt((PricingRule r) -> scopeRank(r, resource))
                .thenComparingInt(PricingRule::getPriority)
                .thenComparing(
                        PricingRule::getCreatedAt,
                        Comparator.nullsFirst(Comparator.naturalOrder())
                )
                .thenComparing(
                        r -> r.getId() == null ? "" : r.getId().toString()
                );
    }

    private record RawSegment(PricingRule rule, LocalTime startTime, LocalTime endTime) {
    }
}
