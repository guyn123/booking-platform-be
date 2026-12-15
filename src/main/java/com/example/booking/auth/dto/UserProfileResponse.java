package com.example.booking.auth.dto;

import com.example.booking.auth.entity.AppUser;
import com.example.booking.auth.entity.enums.UserRole;
import com.example.booking.auth.entity.enums.UserStatus;

import java.time.Instant;
import java.util.UUID;

public record UserProfileResponse(
        UUID id,
        UUID tenantId,
        String email,
        String fullName,
        String phone,
        UserRole role,
        UserStatus status,
        Instant emailVerifiedAt,
        Instant lastLoginAt
) {
    public static UserProfileResponse from(AppUser user) {
        return new UserProfileResponse(
                user.getId(),
                user.getTenantId(),
                user.getEmail(),
                user.getFullName(),
                user.getPhone(),
                user.getRole(),
                user.getStatus(),
                user.getEmailVerifiedAt(),
                user.getLastLoginAt()
        );
    }
}
