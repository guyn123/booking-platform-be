package com.example.booking.staff.dto;

import com.example.booking.staff.entity.StaffInvitation;
import com.example.booking.staff.entity.enums.StaffInvitationStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * Thông tin một lời mời nhân viên hiển thị trong bảng quản trị của OWNER.
 */
public record StaffInvitationResponse(
        UUID id,
        String email,
        StaffInvitationStatus status,
        UUID invitedBy,
        String invitedByName,
        Instant expiresAt,
        Instant acceptedAt,
        Instant createdAt
) {
    public static StaffInvitationResponse from(StaffInvitation inv, String invitedByName, Instant now) {
        StaffInvitationStatus status;
        if (inv.getAcceptedAt() != null) {
            status = StaffInvitationStatus.ACCEPTED;
        } else if (!inv.getExpiresAt().isAfter(now)) {
            status = StaffInvitationStatus.EXPIRED;
        } else {
            status = StaffInvitationStatus.PENDING;
        }
        return new StaffInvitationResponse(
                inv.getId(),
                inv.getEmail(),
                status,
                inv.getInvitedBy(),
                invitedByName,
                inv.getExpiresAt(),
                inv.getAcceptedAt(),
                inv.getCreatedAt()
        );
    }
}
