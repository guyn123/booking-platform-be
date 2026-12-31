package com.example.booking.staff.service;

import com.example.booking.audit.service.AuditLogService;
import com.example.booking.auth.dto.AuthResponse;
import com.example.booking.auth.dto.UserProfileResponse;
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
import com.example.booking.notification.repository.EmailOutboxRepository;
import com.example.booking.staff.dto.*;
import com.example.booking.staff.entity.StaffInvitation;
import com.example.booking.staff.entity.enums.StaffInvitationStatus;
import com.example.booking.staff.repository.StaffInvitationRepository;
import com.example.booking.tenant.entity.Tenant;
import com.example.booking.tenant.entity.enums.TenantStatus;
import com.example.booking.tenant.repository.TenantRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class StaffServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-31T02:00:00Z");

    @Mock
    private StaffInvitationRepository invitationRepository;
    @Mock
    private AppUserRepository appUserRepository;
    @Mock
    private RefreshTokenRepository refreshTokenRepository;
    @Mock
    private TenantRepository tenantRepository;
    @Mock
    private EmailOutboxRepository emailOutboxRepository;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Mock
    private AuthService authService;
    @Mock
    private AuditLogService auditLogService;

    private StaffService staffService;

    @BeforeEach
    void setUp() {
        staffService = new StaffService(
                invitationRepository,
                appUserRepository,
                refreshTokenRepository,
                tenantRepository,
                emailOutboxRepository,
                passwordEncoder,
                authService,
                auditLogService,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void createInvitation_validEmail_storesHashedTokenEnqueuesEmailAndReturnsRawLink() {
        UUID tenantId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        Tenant tenant = Tenant.builder().id(tenantId).name("FitZone Arena").status(TenantStatus.ACTIVE).build();
        AppUser owner = AppUser.builder().id(ownerId).tenantId(tenantId).fullName("Chủ Sân").role(UserRole.OWNER).build();

        when(tenantRepository.findById(tenantId)).thenReturn(Optional.of(tenant));
        when(appUserRepository.findByEmailIgnoreCase("nv.moi@example.com")).thenReturn(Optional.empty());
        when(invitationRepository.existsActiveInvitation(tenantId, "nv.moi@example.com", NOW)).thenReturn(false);
        when(invitationRepository.saveAndFlush(any(StaffInvitation.class))).thenAnswer(inv -> {
            StaffInvitation s = inv.getArgument(0);
            s.setId(UUID.randomUUID());
            return s;
        });
        when(appUserRepository.findById(ownerId)).thenReturn(Optional.of(owner));

        CreatedStaffInvitationResponse result = staffService.createInvitation(
                tenantId, ownerId, new CreateStaffInvitationRequest("  NV.MOI@Example.com ", 72)
        );

        assertThat(result.inviteToken()).isNotBlank();
        assertThat(result.invitePath()).isEqualTo("/accept-invite?token=" + result.inviteToken());
        assertThat(result.invitation().email()).isEqualTo("nv.moi@example.com");
        assertThat(result.invitation().status()).isEqualTo(StaffInvitationStatus.PENDING);
        assertThat(result.invitation().invitedByName()).isEqualTo("Chủ Sân");
        assertThat(result.invitation().expiresAt()).isEqualTo(NOW.plus(Duration.ofHours(72)));

        ArgumentCaptor<StaffInvitation> invCaptor = ArgumentCaptor.forClass(StaffInvitation.class);
        verify(invitationRepository).saveAndFlush(invCaptor.capture());
        assertThat(invCaptor.getValue().getTokenHash()).isEqualTo(HashUtils.sha256Hex(result.inviteToken()));

        ArgumentCaptor<EmailOutbox> mailCaptor = ArgumentCaptor.forClass(EmailOutbox.class);
        verify(emailOutboxRepository).save(mailCaptor.capture());
        assertThat(mailCaptor.getValue().getTemplate()).isEqualTo("STAFF_INVITATION");
        assertThat(mailCaptor.getValue().getToEmail()).isEqualTo("nv.moi@example.com");
    }

    @Test
    void createInvitation_duplicatePendingInvite_throwsConflict() {
        UUID tenantId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        when(tenantRepository.findById(tenantId))
                .thenReturn(Optional.of(Tenant.builder().id(tenantId).name("FitZone").status(TenantStatus.ACTIVE).build()));
        when(appUserRepository.findByEmailIgnoreCase("nv@example.com")).thenReturn(Optional.empty());
        when(invitationRepository.existsActiveInvitation(tenantId, "nv@example.com", NOW)).thenReturn(true);

        assertThatThrownBy(() -> staffService.createInvitation(
                tenantId, ownerId, new CreateStaffInvitationRequest("nv@example.com", null)
        ))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVITATION_ALREADY_PENDING);
    }

    @Test
    void createInvitation_existingOtherTenantStaff_throwsConflict() {
        UUID tenantId = UUID.randomUUID();
        UUID otherTenantId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        AppUser otherStaff = AppUser.builder()
                .id(UUID.randomUUID())
                .tenantId(otherTenantId)
                .email("other.staff@example.com")
                .role(UserRole.STAFF)
                .status(UserStatus.ACTIVE)
                .build();

        when(tenantRepository.findById(tenantId))
                .thenReturn(Optional.of(Tenant.builder().id(tenantId).name("FitZone").status(TenantStatus.ACTIVE).build()));
        when(appUserRepository.findByEmailIgnoreCase("other.staff@example.com")).thenReturn(Optional.of(otherStaff));

        assertThatThrownBy(() -> staffService.createInvitation(
                tenantId, ownerId, new CreateStaffInvitationRequest("other.staff@example.com", null)
        ))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.STAFF_EMAIL_CONFLICT);
    }

    @Test
    void acceptInvitation_newUser_createsStaffAccountMarksAcceptedAndIssuesSession() {
        UUID tenantId = UUID.randomUUID();
        String rawToken = "unit-test-invite-token-123";
        String tokenHash = HashUtils.sha256Hex(rawToken);
        StaffInvitation inv = StaffInvitation.builder()
                .id(UUID.randomUUID())
                .tenantId(tenantId)
                .email("new.staff@example.com")
                .tokenHash(tokenHash)
                .expiresAt(NOW.plus(Duration.ofDays(3)))
                .createdAt(NOW.minus(Duration.ofHours(1)))
                .build();

        when(invitationRepository.findByTokenHashForUpdate(tokenHash)).thenReturn(Optional.of(inv));
        when(tenantRepository.findById(tenantId))
                .thenReturn(Optional.of(Tenant.builder().id(tenantId).name("FitZone").status(TenantStatus.ACTIVE).build()));
        when(appUserRepository.findByEmailIgnoreCase("new.staff@example.com")).thenReturn(Optional.empty());
        when(passwordEncoder.encode("Staff@12345")).thenReturn("bcrypt-hash");
        when(appUserRepository.saveAndFlush(any(AppUser.class))).thenAnswer(a -> {
            AppUser u = a.getArgument(0);
            u.setId(UUID.randomUUID());
            return u;
        });
        when(invitationRepository.saveAndFlush(any(StaffInvitation.class))).thenAnswer(a -> a.getArgument(0));
        when(authService.issueSessionForUser(any(AppUser.class), eq("JUnit"))).thenAnswer(a -> {
            AppUser u = a.getArgument(0);
            return AuthResponse.bearer("access-jwt", 900_000L, "refresh-jwt", UserProfileResponse.from(u));
        });

        AuthResponse response = staffService.acceptInvitation(
                rawToken,
                new AcceptStaffInvitationRequest("Nguyễn Lễ Tân", "0912345678", "Staff@12345"),
                "JUnit"
        );

        assertThat(response.user().role()).isEqualTo(UserRole.STAFF);
        assertThat(response.user().tenantId()).isEqualTo(tenantId);
        assertThat(response.user().fullName()).isEqualTo("Nguyễn Lễ Tân");
        assertThat(inv.getAcceptedAt()).isEqualTo(NOW);
    }

    @Test
    void acceptInvitation_existingCustomerWrongPassword_rejectsWithoutMutating() {
        UUID tenantId = UUID.randomUUID();
        String rawToken = "existing-customer-token";
        String tokenHash = HashUtils.sha256Hex(rawToken);
        StaffInvitation inv = StaffInvitation.builder()
                .id(UUID.randomUUID())
                .tenantId(tenantId)
                .email("customer@example.com")
                .tokenHash(tokenHash)
                .expiresAt(NOW.plus(Duration.ofDays(2)))
                .build();
        AppUser customer = AppUser.builder()
                .id(UUID.randomUUID())
                .tenantId(null)
                .email("customer@example.com")
                .passwordHash("stored-hash")
                .fullName("Khách Cũ")
                .role(UserRole.CUSTOMER)
                .status(UserStatus.ACTIVE)
                .build();

        when(invitationRepository.findByTokenHashForUpdate(tokenHash)).thenReturn(Optional.of(inv));
        when(tenantRepository.findById(tenantId))
                .thenReturn(Optional.of(Tenant.builder().id(tenantId).name("FitZone").status(TenantStatus.ACTIVE).build()));
        when(appUserRepository.findByEmailIgnoreCase("customer@example.com")).thenReturn(Optional.of(customer));
        when(passwordEncoder.matches("WrongPass123", "stored-hash")).thenReturn(false);

        assertThatThrownBy(() -> staffService.acceptInvitation(
                rawToken,
                new AcceptStaffInvitationRequest(null, null, "WrongPass123"),
                "JUnit"
        ))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_CREDENTIALS);

        assertThat(customer.getRole()).isEqualTo(UserRole.CUSTOMER);
        assertThat(customer.getTenantId()).isNull();
        assertThat(inv.getAcceptedAt()).isNull();
        verify(appUserRepository, never()).saveAndFlush(any());
    }

    @Test
    void acceptInvitation_expiredToken_throwsInvitationExpired() {
        String rawToken = "expired-token";
        String tokenHash = HashUtils.sha256Hex(rawToken);
        StaffInvitation inv = StaffInvitation.builder()
                .id(UUID.randomUUID())
                .tenantId(UUID.randomUUID())
                .email("late@example.com")
                .tokenHash(tokenHash)
                .expiresAt(NOW.minus(Duration.ofMinutes(1)))
                .build();

        when(invitationRepository.findByTokenHashForUpdate(tokenHash)).thenReturn(Optional.of(inv));

        assertThatThrownBy(() -> staffService.acceptInvitation(
                rawToken,
                new AcceptStaffInvitationRequest("Late Staff", null, "Staff@12345"),
                "JUnit"
        ))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVITATION_EXPIRED);
    }

    @Test
    void updateStaffStatus_lockingOwnerSelf_throwsForbidden() {
        UUID tenantId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        AppUser owner = AppUser.builder()
                .id(ownerId)
                .tenantId(tenantId)
                .role(UserRole.OWNER)
                .status(UserStatus.ACTIVE)
                .build();

        when(appUserRepository.findByIdAndTenantId(ownerId, tenantId)).thenReturn(Optional.of(owner));

        assertThatThrownBy(() -> staffService.updateStaffStatus(
                tenantId, ownerId, ownerId, new UpdateStaffStatusRequest(UserStatus.LOCKED)
        ))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.FORBIDDEN);
    }

    @Test
    void removeStaffMember_demotesToCustomerClearsTenantAndRevokesRefreshTokens() {
        UUID tenantId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UUID staffId = UUID.randomUUID();
        AppUser staff = AppUser.builder()
                .id(staffId)
                .tenantId(tenantId)
                .email("staff@example.com")
                .fullName("Lễ Tân 01")
                .role(UserRole.STAFF)
                .status(UserStatus.ACTIVE)
                .build();

        when(appUserRepository.findByIdAndTenantId(staffId, tenantId)).thenReturn(Optional.of(staff));
        when(appUserRepository.saveAndFlush(any(AppUser.class))).thenAnswer(a -> a.getArgument(0));

        staffService.removeStaffMember(tenantId, ownerId, staffId);

        assertThat(staff.getRole()).isEqualTo(UserRole.CUSTOMER);
        assertThat(staff.getTenantId()).isNull();
        verify(refreshTokenRepository).revokeAllActiveByUserId(staffId, NOW);
    }
}
