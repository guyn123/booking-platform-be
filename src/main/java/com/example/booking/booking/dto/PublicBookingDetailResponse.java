package com.example.booking.booking.dto;

import com.example.booking.booking.entity.enums.BookingSource;
import com.example.booking.booking.entity.enums.BookingStatus;
import com.example.booking.booking.entity.enums.CancelledBy;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record PublicBookingDetailResponse(
        UUID id,
        String code,
        BookingStatus status,
        BookingSource source,
        UUID venueId,
        String venueSlug,
        String venueName,
        String venueAddress,
        String venuePhone,
        String timezone,
        UUID resourceId,
        String resourceName,
        String resourceTypeName,
        LocalDate date,
        LocalTime startTime,
        LocalTime endTime,
        Instant startAt,
        Instant endAt,
        long durationMinutes,
        String guestName,
        String guestPhone,
        String guestEmail,
        Short participants,
        String purpose,
        String note,
        long priceTotal,
        long depositRequired,
        long netPaid,
        String paymentStatus,
        List<Map<String, Object>> priceBreakdown,
        Instant confirmedAt,
        Instant checkedInAt,
        Instant cancelledAt,
        CancelledBy cancelledBy,
        String cancelReason,
        int freeCancelHours,
        Instant freeCancelDeadline,
        boolean canCancel,
        boolean freeCancelEligible,
        Instant createdAt
) {
}
