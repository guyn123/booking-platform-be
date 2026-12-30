package com.example.booking.staff.dto;

import java.util.List;

/**
 * Tổng quan nhân sự và danh sách lời mời nhân viên thuộc tổ chức của OWNER.
 */
public record StaffOverviewResponse(
        List<StaffMemberResponse> members,
        List<StaffInvitationResponse> invitations
) {
}
