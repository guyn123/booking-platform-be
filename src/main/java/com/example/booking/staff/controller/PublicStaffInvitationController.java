package com.example.booking.staff.controller;

import com.example.booking.auth.dto.AuthResponse;
import com.example.booking.common.api.ApiResponse;
import com.example.booking.staff.dto.AcceptStaffInvitationRequest;
import com.example.booking.staff.dto.PublicStaffInvitationResponse;
import com.example.booking.staff.service.StaffService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * REST API công khai kiểm tra và chấp nhận lời mời nhân viên theo mã {@code token} một lần.
 */
@RestController
@RequestMapping("/api/v1/public/staff-invitations")
@RequiredArgsConstructor
public class PublicStaffInvitationController {

    private final StaffService staffService;

    @GetMapping("/{token}")
    public ApiResponse<PublicStaffInvitationResponse> inspectInvitation(@PathVariable String token) {
        return ApiResponse.ok(staffService.inspectInvitation(token));
    }

    @PostMapping("/{token}/accept")
    public ApiResponse<AuthResponse> acceptInvitation(
            @PathVariable String token,
            @Valid @RequestBody AcceptStaffInvitationRequest request,
            HttpServletRequest httpRequest
    ) {
        AuthResponse auth = staffService.acceptInvitation(
                token,
                request,
                httpRequest.getHeader("User-Agent")
        );
        return ApiResponse.ok("Chấp nhận lời mời nhân viên thành công", auth);
    }
}
