package com.example.booking.staff.dto;

import com.example.booking.staff.entity.enums.StaffInvitationStatus;

import java.time.Instant;

/**
 * Thông tin công khai của lời mời nhân viên trả về khi mở trang {@code /accept-invite?token=...}.
 */
public record PublicStaffInvitationResponse(
        String tenantName,
        String email,
        String invitedByName,
        StaffInvitationStatus status,
        Instant expiresAt,
        boolean existingAccount,
        boolean existingAccountEligible,
        String ineligibleReason
) {
}
