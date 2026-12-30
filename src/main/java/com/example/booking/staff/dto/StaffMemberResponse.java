package com.example.booking.staff.dto;

import com.example.booking.auth.entity.AppUser;
import com.example.booking.auth.entity.enums.UserRole;
import com.example.booking.auth.entity.enums.UserStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * Thông tin thành viên (OWNER / STAFF) thuộc một tổ chức.
 */
public record StaffMemberResponse(
        UUID id,
        String email,
        String fullName,
        String phone,
        UserRole role,
        UserStatus status,
        Instant lastLoginAt,
        Instant createdAt
) {
    public static StaffMemberResponse from(AppUser user) {
        return new StaffMemberResponse(
                user.getId(),
                user.getEmail(),
                user.getFullName(),
                user.getPhone(),
                user.getRole(),
                user.getStatus(),
                user.getLastLoginAt(),
                user.getCreatedAt()
        );
    }
}
