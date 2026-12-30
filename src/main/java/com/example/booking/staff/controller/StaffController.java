package com.example.booking.staff.controller;

import com.example.booking.common.api.ApiResponse;
import com.example.booking.security.SecurityUtils;
import com.example.booking.security.UserPrincipal;
import com.example.booking.staff.dto.*;
import com.example.booking.staff.service.StaffService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/**
 * REST API dành riêng cho Chủ cơ sở ({@code OWNER}) quản lý nhân sự và lời mời nhân viên
 * trong phạm vi {@code tenant_id} của mình. Nhân viên ({@code STAFF}) bị chặn 403 tuyệt đối.
 */
@RestController
@RequestMapping("/api/v1/owner/staff")
@PreAuthorize("hasRole('OWNER')")
@RequiredArgsConstructor
public class StaffController {

    private final StaffService staffService;

    @GetMapping
    public ApiResponse<StaffOverviewResponse> getStaffOverview() {
        return ApiResponse.ok(staffService.getStaffOverview(SecurityUtils.getCurrentTenantId()));
    }

    @PostMapping("/invitations")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<CreatedStaffInvitationResponse> createInvitation(
            @Valid @RequestBody CreateStaffInvitationRequest request
    ) {
        UserPrincipal principal = SecurityUtils.getCurrentPrincipal();
        CreatedStaffInvitationResponse created = staffService.createInvitation(
                principal.getTenantId(),
                principal.getId(),
                request
        );
        return ApiResponse.ok("Đã tạo lời mời nhân viên thành công", created);
    }

    @PostMapping("/invitations/{invitationId}/resend")
    public ApiResponse<CreatedStaffInvitationResponse> resendInvitation(@PathVariable UUID invitationId) {
        UserPrincipal principal = SecurityUtils.getCurrentPrincipal();
        CreatedStaffInvitationResponse resent = staffService.resendInvitation(
                principal.getTenantId(),
                principal.getId(),
                invitationId
        );
        return ApiResponse.ok("Đã tạo lại liên kết lời mời nhân viên mới", resent);
    }

    @DeleteMapping("/invitations/{invitationId}")
    public ApiResponse<Void> revokeInvitation(@PathVariable UUID invitationId) {
        staffService.revokeInvitation(SecurityUtils.getCurrentTenantId(), invitationId);
        return ApiResponse.ok("Đã thu hồi lời mời nhân viên", null);
    }

    @PatchMapping("/{staffUserId}/status")
    public ApiResponse<StaffMemberResponse> updateStaffStatus(
            @PathVariable UUID staffUserId,
            @Valid @RequestBody UpdateStaffStatusRequest request
    ) {
        UserPrincipal principal = SecurityUtils.getCurrentPrincipal();
        StaffMemberResponse updated = staffService.updateStaffStatus(
                principal.getTenantId(),
                principal.getId(),
                staffUserId,
                request
        );
        return ApiResponse.ok("Đã cập nhật trạng thái nhân viên thành công", updated);
    }

    @DeleteMapping("/{staffUserId}")
    public ApiResponse<Void> removeStaffMember(@PathVariable UUID staffUserId) {
        UserPrincipal principal = SecurityUtils.getCurrentPrincipal();
        staffService.removeStaffMember(
                principal.getTenantId(),
                principal.getId(),
                staffUserId
        );
        return ApiResponse.ok("Đã gỡ nhân viên khỏi tổ chức", null);
    }
}
