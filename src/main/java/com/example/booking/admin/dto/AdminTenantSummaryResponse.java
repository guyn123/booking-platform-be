package com.example.booking.admin.dto;

import com.example.booking.tenant.entity.enums.TenantStatus;

import java.time.Instant;
import java.util.UUID;

public record AdminTenantSummaryResponse(
        UUID id,
        String name,
        TenantStatus status,
        String planCode,
        String planName,
        Instant planExpiresAt,
        String suspendedReason,
        String ownerName,
        String ownerEmail,
        String ownerPhone,
        long venueCount,
        long staffCount,
        long activeResources,
        Integer maxResources,
        boolean hasReports,
        Instant createdAt,
        Instant updatedAt
) {
}
