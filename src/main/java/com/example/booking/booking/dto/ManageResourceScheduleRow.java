package com.example.booking.booking.dto;

import java.util.List;
import java.util.UUID;

public record ManageResourceScheduleRow(
        UUID resourceId,
        UUID resourceTypeId,
        String resourceTypeName,
        String name,
        Integer capacity,
        short slotMinutes,
        boolean active,
        List<ManageBookingItemResponse> bookings
) {
}
