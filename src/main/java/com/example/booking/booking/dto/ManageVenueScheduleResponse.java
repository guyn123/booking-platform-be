package com.example.booking.booking.dto;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

public record ManageVenueScheduleResponse(
        UUID venueId,
        String slug,
        String venueName,
        String timezone,
        LocalDate date,
        short dayOfWeek,
        boolean open,
        LocalTime openTime,
        LocalTime closeTime,
        ScheduleStatsSummary stats,
        List<ManageResourceScheduleRow> resources
) {
    public record ScheduleStatsSummary(
            int totalActiveBookings,
            int heldCount,
            int confirmedCount,
            int checkedInCount,
            int completedCount,
            int cancelledCount,
            long expectedRevenue
    ) {
    }
}
