package com.example.booking.venue.dto;

import com.example.booking.policy.entity.BookingPolicy;

import java.math.BigDecimal;

public record PublicBookingPolicySummary(
        boolean requireLogin,
        short holdMinutes,
        Short minDurationMinutes,
        Short maxDurationMinutes,
        BigDecimal maxHoursPerWeek,
        int minAdvanceMinutes,
        int maxAdvanceDays,
        int freeCancelHours,
        short depositPercent
) {
    public static PublicBookingPolicySummary fromOrDefault(BookingPolicy policy) {
        if (policy == null) {
            return new PublicBookingPolicySummary(
                    false,
                    BookingPolicy.DEFAULT_HOLD_MINUTES,
                    null,
                    null,
                    null,
                    BookingPolicy.DEFAULT_MIN_ADVANCE_MINUTES,
                    BookingPolicy.DEFAULT_MAX_ADVANCE_DAYS,
                    BookingPolicy.DEFAULT_FREE_CANCEL_HOURS,
                    BookingPolicy.DEFAULT_DEPOSIT_PERCENT
            );
        }
        return new PublicBookingPolicySummary(
                policy.isRequireLogin(),
                policy.getHoldMinutes(),
                policy.getMinDurationMinutes(),
                policy.getMaxDurationMinutes(),
                policy.getMaxHoursPerWeek(),
                policy.getMinAdvanceMinutes(),
                policy.getMaxAdvanceDays(),
                policy.getFreeCancelHours(),
                policy.getDepositPercent()
        );
    }
}
