package com.example.booking.staff.dto;

/**
 * Kết quả trả về một lần khi OWNER tạo mới hoặc gửi lại lời mời nhân viên,
 * kèm mã thô ({@code inviteToken}) và đường dẫn tương đối ({@code invitePath}) để sao chép gửi trực tiếp.
 */
public record CreatedStaffInvitationResponse(
        StaffInvitationResponse invitation,
        String inviteToken,
        String invitePath
) {
}
