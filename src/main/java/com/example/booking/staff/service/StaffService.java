package com.example.booking.staff.service;

import com.example.booking.audit.service.AuditLogService;
import com.example.booking.auth.dto.AuthResponse;
import com.example.booking.auth.entity.AppUser;
import com.example.booking.auth.entity.enums.UserRole;
import com.example.booking.auth.entity.enums.UserStatus;
import com.example.booking.auth.repository.AppUserRepository;
import com.example.booking.auth.repository.RefreshTokenRepository;
import com.example.booking.auth.service.AuthService;
import com.example.booking.common.exception.AppException;
import com.example.booking.common.exception.ErrorCode;
import com.example.booking.common.util.HashUtils;
import com.example.booking.notification.entity.EmailOutbox;
import com.example.booking.notification.entity.enums.EmailStatus;
import com.example.booking.notification.repository.EmailOutboxRepository;
import com.example.booking.staff.dto.*;
import com.example.booking.staff.entity.StaffInvitation;
import com.example.booking.staff.entity.enums.StaffInvitationStatus;
import com.example.booking.staff.repository.StaffInvitationRepository;
import com.example.booking.tenant.entity.Tenant;
import com.example.booking.tenant.entity.enums.TenantStatus;
import com.example.booking.tenant.repository.TenantRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Nghiệp vụ quản lý nhân sự của tổ chức (chỉ {@code OWNER}) và luồng mời / chấp nhận lời mời nhân viên
 * ({@code staff_invitation}), đảm bảo cô lập tuyệt đối theo {@code tenant_id} và tuân thủ ràng buộc
 * {@code app_user_role_tenant_chk}.
 */
@Service
@RequiredArgsConstructor
public class StaffService {

    public static final int DEFAULT_EXPIRES_IN_HOURS = 168; // 7 ngày
    private static final int MIN_NEW_PASSWORD_LENGTH = 8;

    private final StaffInvitationRepository invitationRepository;
    private final AppUserRepository appUserRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final TenantRepository tenantRepository;
    private final EmailOutboxRepository emailOutboxRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthService authService;
    private final AuditLogService auditLogService;
    private final Clock clock;

    @Transactional(readOnly = true)
    public StaffOverviewResponse getStaffOverview(UUID tenantId) {
        UUID validTenantId = requireTenantId(tenantId);
        Instant now = Instant.now(clock);

        List<AppUser> members = appUserRepository.findAllByTenantIdOrderByCreatedAtAsc(validTenantId);
        List<StaffInvitation> invitations = invitationRepository.findAllByTenantIdOrderByCreatedAtDesc(validTenantId);

        Map<UUID, String> nameByUserId = new LinkedHashMap<>();
        for (AppUser m : members) {
            nameByUserId.put(m.getId(), m.getFullName());
        }

        Set<UUID> missingInviterIds = invitations.stream()
                .map(StaffInvitation::getInvitedBy)
                .filter(Objects::nonNull)
                .filter(id -> !nameByUserId.containsKey(id))
                .collect(Collectors.toSet());
        if (!missingInviterIds.isEmpty()) {
            appUserRepository.findAllById(missingInviterIds)
                    .forEach(u -> nameByUserId.put(u.getId(), u.getFullName()));
        }

        List<StaffMemberResponse> memberResponses = members.stream()
                .map(StaffMemberResponse::from)
                .toList();
        List<StaffInvitationResponse> invitationResponses = invitations.stream()
                .map(inv -> StaffInvitationResponse.from(
                        inv,
                        inv.getInvitedBy() == null ? null : nameByUserId.get(inv.getInvitedBy()),
                        now
                ))
                .toList();

        return new StaffOverviewResponse(memberResponses, invitationResponses);
    }

    @Transactional
    public CreatedStaffInvitationResponse createInvitation(
            UUID tenantId,
            UUID ownerUserId,
            CreateStaffInvitationRequest request
    ) {
        UUID validTenantId = requireTenantId(tenantId);
        Tenant tenant = requireActiveTenant(validTenantId);
        String email = normalizeEmail(request.email());

        validateEmailCanBeInvited(validTenantId, email);

        Instant now = Instant.now(clock);
        if (invitationRepository.existsActiveInvitation(validTenantId, email, now)) {
            throw new AppException(ErrorCode.INVITATION_ALREADY_PENDING);
        }

        int expiresInHours = request.expiresInHours() == null
                ? DEFAULT_EXPIRES_IN_HOURS
                : request.expiresInHours();
        Instant expiresAt = now.plus(Duration.ofHours(expiresInHours));
        String rawToken = HashUtils.generateSecureToken();
        String tokenHash = HashUtils.sha256Hex(rawToken);

        StaffInvitation saved = invitationRepository.saveAndFlush(StaffInvitation.builder()
                .tenantId(validTenantId)
                .email(email)
                .tokenHash(tokenHash)
                .invitedBy(ownerUserId)
                .expiresAt(expiresAt)
                .createdAt(now)
                .build());

        AppUser inviter = ownerUserId == null ? null : appUserRepository.findById(ownerUserId).orElse(null);
        String inviterName = inviter == null ? null : inviter.getFullName();
        String invitePath = "/accept-invite?token=" + rawToken;

        enqueueInvitationEmail(validTenantId, tenant.getName(), inviterName, email, invitePath, expiresAt, now);

        Map<String, Object> auditDetail = new LinkedHashMap<>();
        auditDetail.put("email", email);
        auditDetail.put("expiresAt", expiresAt.toString());
        auditLogService.record(validTenantId, "STAFF_INVITED", "STAFF_INVITATION", saved.getId().toString(), auditDetail);

        return new CreatedStaffInvitationResponse(
                StaffInvitationResponse.from(saved, inviterName, now),
                rawToken,
                invitePath
        );
    }

    @Transactional
    public CreatedStaffInvitationResponse resendInvitation(
            UUID tenantId,
            UUID ownerUserId,
            UUID invitationId
    ) {
        UUID validTenantId = requireTenantId(tenantId);
        Tenant tenant = requireActiveTenant(validTenantId);

        StaffInvitation existing = invitationRepository.findByIdAndTenantId(invitationId, validTenantId)
                .orElseThrow(() -> new AppException(ErrorCode.INVITATION_NOT_FOUND));

        if (existing.getAcceptedAt() != null) {
            throw new AppException(ErrorCode.INVITATION_ALREADY_ACCEPTED);
        }

        validateEmailCanBeInvited(validTenantId, existing.getEmail());

        Instant now = Instant.now(clock);
        Instant newExpiresAt = now.plus(Duration.ofHours(DEFAULT_EXPIRES_IN_HOURS));
        String rawToken = HashUtils.generateSecureToken();
        existing.setTokenHash(HashUtils.sha256Hex(rawToken));
        existing.setInvitedBy(ownerUserId);
        existing.setExpiresAt(newExpiresAt);
        StaffInvitation saved = invitationRepository.saveAndFlush(existing);

        AppUser inviter = ownerUserId == null ? null : appUserRepository.findById(ownerUserId).orElse(null);
        String inviterName = inviter == null ? null : inviter.getFullName();
        String invitePath = "/accept-invite?token=" + rawToken;

        enqueueInvitationEmail(validTenantId, tenant.getName(), inviterName, saved.getEmail(), invitePath, newExpiresAt, now);

        return new CreatedStaffInvitationResponse(
                StaffInvitationResponse.from(saved, inviterName, now),
                rawToken,
                invitePath
        );
    }

    @Transactional
    public void revokeInvitation(UUID tenantId, UUID invitationId) {
        UUID validTenantId = requireTenantId(tenantId);
        StaffInvitation existing = invitationRepository.findByIdAndTenantId(invitationId, validTenantId)
                .orElseThrow(() -> new AppException(ErrorCode.INVITATION_NOT_FOUND));

        if (existing.getAcceptedAt() != null) {
            throw new AppException(ErrorCode.INVITATION_ALREADY_ACCEPTED);
        }
        invitationRepository.delete(existing);

        Map<String, Object> auditDetail = new LinkedHashMap<>();
        auditDetail.put("email", existing.getEmail());
        auditLogService.record(validTenantId, "STAFF_INVITATION_REVOKED", "STAFF_INVITATION", existing.getId().toString(), auditDetail);
    }

    @Transactional
    public StaffMemberResponse updateStaffStatus(
            UUID tenantId,
            UUID ownerUserId,
            UUID staffUserId,
            UpdateStaffStatusRequest request
    ) {
        UUID validTenantId = requireTenantId(tenantId);
        AppUser target = requireManageableStaff(validTenantId, ownerUserId, staffUserId);
        UserStatus previousStatus = target.getStatus();

        target.setStatus(request.status());
        AppUser saved = appUserRepository.saveAndFlush(target);

        if (request.status() == UserStatus.LOCKED) {
            refreshTokenRepository.revokeAllActiveByUserId(saved.getId(), Instant.now(clock));
        }

        Map<String, Object> auditDetail = new LinkedHashMap<>();
        auditDetail.put("email", saved.getEmail());
        auditDetail.put("fromStatus", previousStatus.name());
        auditDetail.put("toStatus", saved.getStatus().name());
        auditLogService.record(validTenantId, "STAFF_STATUS_UPDATED", "APP_USER", saved.getId().toString(), auditDetail);

        return StaffMemberResponse.from(saved);
    }

    @Transactional
    public void removeStaffMember(UUID tenantId, UUID ownerUserId, UUID staffUserId) {
        UUID validTenantId = requireTenantId(tenantId);
        AppUser target = requireManageableStaff(validTenantId, ownerUserId, staffUserId);

        // Chuyển về CUSTOMER + xóa tenant_id trong cùng lệnh lưu để tuân thủ app_user_role_tenant_chk
        target.setRole(UserRole.CUSTOMER);
        target.setTenantId(null);
        appUserRepository.saveAndFlush(target);

        refreshTokenRepository.revokeAllActiveByUserId(target.getId(), Instant.now(clock));

        Map<String, Object> auditDetail = new LinkedHashMap<>();
        auditDetail.put("email", target.getEmail());
        auditDetail.put("fullName", target.getFullName());
        auditLogService.record(validTenantId, "STAFF_REMOVED", "APP_USER", target.getId().toString(), auditDetail);
    }

    @Transactional(readOnly = true)
    public PublicStaffInvitationResponse inspectInvitation(String rawToken) {
        String tokenHash = hashTokenOrThrow(rawToken);
        StaffInvitation invitation = invitationRepository.findByTokenHash(tokenHash)
                .orElseThrow(() -> new AppException(ErrorCode.INVITATION_NOT_FOUND));

        Tenant tenant = tenantRepository.findById(invitation.getTenantId())
                .orElseThrow(() -> new AppException(ErrorCode.TENANT_NOT_FOUND));

        Instant now = Instant.now(clock);
        StaffInvitationStatus status;
        if (invitation.getAcceptedAt() != null) {
            status = StaffInvitationStatus.ACCEPTED;
        } else if (!invitation.getExpiresAt().isAfter(now)) {
            status = StaffInvitationStatus.EXPIRED;
        } else {
            status = StaffInvitationStatus.PENDING;
        }

        String inviterName = invitation.getInvitedBy() == null
                ? null
                : appUserRepository.findById(invitation.getInvitedBy()).map(AppUser::getFullName).orElse(null);

        Optional<AppUser> existingUserOpt = appUserRepository.findByEmailIgnoreCase(invitation.getEmail());
        boolean existingAccount = existingUserOpt.isPresent();
        boolean eligible = true;
        String ineligibleReason = null;

        if (tenant.getStatus() != TenantStatus.ACTIVE) {
            eligible = false;
            ineligibleReason = "Tổ chức này hiện không còn hoạt động";
        } else if (existingUserOpt.isPresent()) {
            AppUser existing = existingUserOpt.get();
            if (existing.getStatus() == UserStatus.LOCKED) {
                eligible = false;
                ineligibleReason = "Tài khoản này đang bị khóa và không thể chấp nhận lời mời";
            } else if (existing.getRole() != UserRole.CUSTOMER || existing.getTenantId() != null) {
                eligible = false;
                ineligibleReason = "Tài khoản này đã thuộc một tổ chức hoặc có vai trò quản trị khác";
            }
        }

        return new PublicStaffInvitationResponse(
                tenant.getName(),
                invitation.getEmail(),
                inviterName,
                status,
                invitation.getExpiresAt(),
                existingAccount,
                eligible,
                ineligibleReason
        );
    }

    @Transactional
    public AuthResponse acceptInvitation(
            String rawToken,
            AcceptStaffInvitationRequest request,
            String userAgent
    ) {
        String tokenHash = hashTokenOrThrow(rawToken);
        StaffInvitation invitation = invitationRepository.findByTokenHashForUpdate(tokenHash)
                .orElseThrow(() -> new AppException(ErrorCode.INVITATION_NOT_FOUND));

        Instant now = Instant.now(clock);
        if (invitation.getAcceptedAt() != null) {
            throw new AppException(ErrorCode.INVITATION_ALREADY_ACCEPTED);
        }
        if (!invitation.getExpiresAt().isAfter(now)) {
            throw new AppException(ErrorCode.INVITATION_EXPIRED);
        }

        Tenant tenant = requireActiveTenant(invitation.getTenantId());
        String normalizedEmail = normalizeEmail(invitation.getEmail());
        Optional<AppUser> existingOpt = appUserRepository.findByEmailIgnoreCase(normalizedEmail);

        AppUser staffUser;
        if (existingOpt.isPresent()) {
            AppUser existing = existingOpt.get();
            if (existing.getStatus() == UserStatus.LOCKED) {
                throw new AppException(ErrorCode.ACCOUNT_LOCKED);
            }
            if (existing.getRole() != UserRole.CUSTOMER || existing.getTenantId() != null) {
                throw new AppException(ErrorCode.STAFF_EMAIL_CONFLICT);
            }
            if (!passwordEncoder.matches(request.password(), existing.getPasswordHash())) {
                throw new AppException(
                        ErrorCode.INVALID_CREDENTIALS,
                        "Mật khẩu tài khoản hiện tại không chính xác"
                );
            }

            existing.setRole(UserRole.STAFF);
            existing.setTenantId(tenant.getId());
            if (existing.getEmailVerifiedAt() == null) {
                existing.setEmailVerifiedAt(now);
            }
            if (trimToNull(request.phone()) != null && trimToNull(existing.getPhone()) == null) {
                existing.setPhone(trimToNull(request.phone()));
            }
            existing.setLastLoginAt(now);
            staffUser = appUserRepository.saveAndFlush(existing);
            refreshTokenRepository.revokeAllActiveByUserId(staffUser.getId(), now);
        } else {
            String fullName = trimToNull(request.fullName());
            if (fullName == null) {
                throw new AppException(ErrorCode.VALIDATION_ERROR, "Vui lòng nhập họ tên nhân viên");
            }
            if (request.password() == null || request.password().length() < MIN_NEW_PASSWORD_LENGTH) {
                throw new AppException(
                        ErrorCode.VALIDATION_ERROR,
                        "Mật khẩu tài khoản mới phải có ít nhất 8 ký tự"
                );
            }

            try {
                staffUser = appUserRepository.saveAndFlush(AppUser.builder()
                        .tenantId(tenant.getId())
                        .email(normalizedEmail)
                        .passwordHash(passwordEncoder.encode(request.password()))
                        .fullName(fullName)
                        .phone(trimToNull(request.phone()))
                        .role(UserRole.STAFF)
                        .status(UserStatus.ACTIVE)
                        .emailVerifiedAt(now)
                        .lastLoginAt(now)
                        .createdAt(now)
                        .updatedAt(now)
                        .build());
            } catch (DataIntegrityViolationException ex) {
                throw new AppException(ErrorCode.STAFF_EMAIL_CONFLICT);
            }
        }

        invitation.setAcceptedAt(now);
        invitationRepository.saveAndFlush(invitation);

        return authService.issueSessionForUser(staffUser, userAgent);
    }

    private void validateEmailCanBeInvited(UUID tenantId, String normalizedEmail) {
        Optional<AppUser> existingOpt = appUserRepository.findByEmailIgnoreCase(normalizedEmail);
        if (existingOpt.isEmpty()) {
            return;
        }
        AppUser existing = existingOpt.get();
        if (tenantId.equals(existing.getTenantId())) {
            throw new AppException(
                    ErrorCode.STAFF_EMAIL_CONFLICT,
                    "Email này đã là thành viên trong tổ chức của bạn"
            );
        }
        if (existing.getRole() != UserRole.CUSTOMER || existing.getTenantId() != null) {
            throw new AppException(
                    ErrorCode.STAFF_EMAIL_CONFLICT,
                    "Email này đã gắn với tổ chức khác hoặc có vai trò quản trị nên không thể mời làm nhân viên"
            );
        }
        if (existing.getStatus() == UserStatus.LOCKED) {
            throw new AppException(
                    ErrorCode.STAFF_EMAIL_CONFLICT,
                    "Tài khoản gắn với email này đang bị khóa"
            );
        }
    }

    private AppUser requireManageableStaff(UUID tenantId, UUID ownerUserId, UUID staffUserId) {
        AppUser target = appUserRepository.findByIdAndTenantId(staffUserId, tenantId)
                .orElseThrow(() -> new AppException(ErrorCode.STAFF_NOT_FOUND));

        if (target.getId().equals(ownerUserId) || target.getRole() != UserRole.STAFF) {
            throw new AppException(
                    ErrorCode.FORBIDDEN,
                    "Chỉ có thể thao tác trên tài khoản nhân viên (STAFF) thuộc tổ chức của bạn"
            );
        }
        return target;
    }

    private Tenant requireActiveTenant(UUID tenantId) {
        Tenant tenant = tenantRepository.findById(tenantId)
                .orElseThrow(() -> new AppException(ErrorCode.TENANT_NOT_FOUND));
        if (tenant.getStatus() != TenantStatus.ACTIVE) {
            throw new AppException(ErrorCode.FORBIDDEN, "Tổ chức đang bị tạm ngưng hoạt động");
        }
        return tenant;
    }

    private void enqueueInvitationEmail(
            UUID tenantId,
            String tenantName,
            String inviterName,
            String toEmail,
            String invitePath,
            Instant expiresAt,
            Instant now
    ) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("tenantName", tenantName);
        payload.put("inviterName", inviterName == null ? "Chủ cơ sở" : inviterName);
        payload.put("invitePath", invitePath);
        payload.put("expiresAt", expiresAt.toString());

        emailOutboxRepository.save(EmailOutbox.builder()
                .tenantId(tenantId)
                .toEmail(toEmail)
                .template("STAFF_INVITATION")
                .subject(String.format("[ĐặtChỗ] Lời mời làm nhân viên tại %s", tenantName))
                .payload(payload)
                .status(EmailStatus.PENDING)
                .nextAttemptAt(now)
                .createdAt(now)
                .build());
    }

    private static String hashTokenOrThrow(String rawToken) {
        String trimmed = trimToNull(rawToken);
        if (trimmed == null) {
            throw new AppException(ErrorCode.INVITATION_NOT_FOUND);
        }
        return HashUtils.sha256Hex(trimmed);
    }

    private static UUID requireTenantId(UUID tenantId) {
        if (tenantId == null) {
            throw new AppException(ErrorCode.FORBIDDEN, "Tài khoản chưa thuộc tổ chức/tenant nào");
        }
        return tenantId;
    }

    private static String normalizeEmail(String rawEmail) {
        String trimmed = trimToNull(rawEmail);
        if (trimmed == null) {
            throw new AppException(ErrorCode.VALIDATION_ERROR, "Email nhân viên không được để trống");
        }
        return trimmed.toLowerCase(Locale.ROOT);
    }

    private static String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
