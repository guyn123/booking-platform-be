package com.example.booking.venue.service;

import com.example.booking.booking.entity.Booking;
import com.example.booking.booking.entity.enums.BookingStatus;
import com.example.booking.common.exception.AppException;
import com.example.booking.common.exception.ErrorCode;
import com.example.booking.policy.entity.BookingPolicy;
import com.example.booking.pricing.dto.PriceCalculationResult;
import com.example.booking.pricing.entity.PricingRule;
import com.example.booking.pricing.service.PricingCalculatorService;
import com.example.booking.resource.entity.Resource;
import com.example.booking.venue.dto.AvailabilitySlotResponse;
import com.example.booking.venue.dto.AvailabilitySlotStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.*;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Pure slot generator converting opening hours, {@code slot_minutes}, active bookings,
 * {@link BookingPolicy}, and {@link PricingRule} into a deterministic day slot grid.
 */
@Component
@RequiredArgsConstructor
public class AvailabilitySlotBuilder {

    public static final Set<BookingStatus> CONFIRMED_BLOCKING_STATUSES = EnumSet.of(
            BookingStatus.CONFIRMED,
            BookingStatus.COMPLETED,
            BookingStatus.NO_SHOW
    );

    private final PricingCalculatorService pricingCalculatorService;

    public List<AvailabilitySlotResponse> buildSlots(
            Resource resource,
            short slotMinutes,
            LocalDate date,
            LocalTime openTime,
            LocalTime closeTime,
            ZoneId venueZone,
            Instant now,
            List<Booking> resourceBookings,
            List<PricingRule> venueActiveRules,
            BookingPolicy policy
    ) {
        if (openTime == null || closeTime == null || !openTime.isBefore(closeTime) || slotMinutes <= 0) {
            return List.of();
        }

        int openMin = toMinutesOfDay(openTime);
        int closeMin = toMinutesOfDay(closeTime);

        int minAdvanceMinutes = policy == null
                ? BookingPolicy.DEFAULT_MIN_ADVANCE_MINUTES
                : policy.getMinAdvanceMinutes();
        int maxAdvanceDays = policy == null
                ? BookingPolicy.DEFAULT_MAX_ADVANCE_DAYS
                : policy.getMaxAdvanceDays();

        LocalDate todayInVenueZone = now.atZone(venueZone).toLocalDate();
        Instant earliestBookableAt = now.plus(Duration.ofMinutes(minAdvanceMinutes));
        boolean beyondAdvanceLimit = date.isAfter(todayInVenueZone.plusDays(maxAdvanceDays));

        List<Booking> safeBookings = resourceBookings == null ? List.of() : resourceBookings;
        List<PricingRule> safeRules = venueActiveRules == null ? List.of() : venueActiveRules;
        List<AvailabilitySlotResponse> slots = new ArrayList<>();

        for (int startMin = openMin; startMin + slotMinutes <= closeMin; startMin += slotMinutes) {
            int endMin = startMin + slotMinutes;
            LocalTime slotStart = LocalTime.of(startMin / 60, startMin % 60);
            LocalTime slotEnd = LocalTime.of(endMin / 60, endMin % 60);

            Instant slotStartAt = ZonedDateTime.of(date, slotStart, venueZone).toInstant();
            Instant slotEndAt = ZonedDateTime.of(date, slotEnd, venueZone).toInstant();

            PriceCalculationResult priceResult = calculateSlotPriceSafely(
                    resource, date, slotStart, slotEnd, safeRules, policy
            );

            AvailabilitySlotStatus status = resolveSlotStatus(
                    slotStartAt,
                    slotEndAt,
                    now,
                    earliestBookableAt,
                    beyondAdvanceLimit,
                    priceResult != null,
                    safeBookings
            );

            Long price = priceResult == null ? null : priceResult.priceTotal();
            Long depositRequired = priceResult == null ? null : priceResult.depositRequired();
            String pricingLabel = extractPricingLabel(priceResult);

            slots.add(new AvailabilitySlotResponse(
                    slotStart,
                    slotEnd,
                    slotStartAt,
                    slotEndAt,
                    slotMinutes,
                    status,
                    status == AvailabilitySlotStatus.AVAILABLE,
                    price,
                    depositRequired,
                    pricingLabel
            ));
        }

        return slots;
    }

    private PriceCalculationResult calculateSlotPriceSafely(
            Resource resource,
            LocalDate date,
            LocalTime slotStart,
            LocalTime slotEnd,
            List<PricingRule> rules,
            BookingPolicy policy
    ) {
        try {
            return pricingCalculatorService.calculate(resource, date, slotStart, slotEnd, rules, policy);
        } catch (AppException ex) {
            if (ex.getErrorCode() == ErrorCode.PRICING_RULE_NOT_FOUND) {
                return null;
            }
            throw ex;
        }
    }

    private AvailabilitySlotStatus resolveSlotStatus(
            Instant slotStartAt,
            Instant slotEndAt,
            Instant now,
            Instant earliestBookableAt,
            boolean beyondAdvanceLimit,
            boolean hasPrice,
            List<Booking> resourceBookings
    ) {
        boolean hasActiveHold = false;

        for (Booking booking : resourceBookings) {
            if (!overlapsHalfOpen(booking.getStartAt(), booking.getEndAt(), slotStartAt, slotEndAt)) {
                continue;
            }
            if (CONFIRMED_BLOCKING_STATUSES.contains(booking.getStatus())) {
                return AvailabilitySlotStatus.BOOKED;
            }
            if (booking.getStatus() == BookingStatus.HELD
                    && booking.getHoldExpiresAt() != null
                    && booking.getHoldExpiresAt().isAfter(now)) {
                hasActiveHold = true;
            }
        }

        if (hasActiveHold) {
            return AvailabilitySlotStatus.HELD;
        }
        if (slotStartAt.isBefore(earliestBookableAt)) {
            return AvailabilitySlotStatus.PAST;
        }
        if (beyondAdvanceLimit) {
            return AvailabilitySlotStatus.UNAVAILABLE;
        }
        if (!hasPrice) {
            return AvailabilitySlotStatus.UNPRICED;
        }
        return AvailabilitySlotStatus.AVAILABLE;
    }

    private boolean overlapsHalfOpen(Instant aStart, Instant aEnd, Instant bStart, Instant bEnd) {
        return aStart.isBefore(bEnd) && aEnd.isAfter(bStart);
    }

    private String extractPricingLabel(PriceCalculationResult priceResult) {
        if (priceResult == null || priceResult.priceBreakdown() == null || priceResult.priceBreakdown().isEmpty()) {
            return null;
        }
        if (priceResult.priceBreakdown().size() == 1) {
            return priceResult.priceBreakdown().get(0).ruleName();
        }
        return "Nhiều khung giá";
    }

    private int toMinutesOfDay(LocalTime time) {
        return time.getHour() * 60 + time.getMinute();
    }
}
