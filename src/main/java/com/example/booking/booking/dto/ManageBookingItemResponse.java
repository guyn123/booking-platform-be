package com.example.booking.booking.dto;

import com.example.booking.booking.entity.enums.BookingSource;
import com.example.booking.booking.entity.enums.BookingStatus;
import com.example.booking.booking.entity.enums.CancelledBy;
import com.example.booking.customerflag.dto.CustomerFlagSummary;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

public record ManageBookingItemResponse(
        UUID id,
        String code,
        BookingStatus status,
        BookingSource source,
        UUID venueId,
        UUID resourceId,
        String resourceName,
        String resourceTypeName,
        LocalDate date,
        LocalTime startTime,
        LocalTime endTime,
        Instant startAt,
        Instant endAt,
        long durationMinutes,
        String customerName,
        String customerPhone,
        String customerEmail,
        Short participants,
        String purpose,
        String note,
        long priceTotal,
        long depositRequired,
        long netPaid,
        String paymentStatus,
        CustomerFlagSummary customerFlag,
        Instant holdExpiresAt,
        Instant confirmedAt,
        Instant checkedInAt,
        Instant cancelledAt,
        CancelledBy cancelledBy,
        String cancelReason,
        long version,
        Instant createdAt
) {
}
