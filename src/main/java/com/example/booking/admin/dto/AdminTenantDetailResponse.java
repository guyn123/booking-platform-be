package com.example.booking.admin.dto;

import com.example.booking.auth.entity.enums.UserRole;
import com.example.booking.auth.entity.enums.UserStatus;
import com.example.booking.venue.entity.enums.VenueStatus;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record AdminTenantDetailResponse(
        AdminTenantSummaryResponse summary,
        List<TenantVenueBrief> venues,
        List<TenantMemberBrief> members,
        List<AdminAuditLogItemResponse> recentAuditLogs
) {
    public record TenantVenueBrief(
            UUID id,
            String name,
            String slug,
            String city,
            String district,
            VenueStatus status,
            Instant createdAt
    ) {
    }

    public record TenantMemberBrief(
            UUID id,
            String fullName,
            String email,
            String phone,
            UserRole role,
            UserStatus status,
            Instant lastLoginAt,
            Instant createdAt
    ) {
    }
}
