package com.example.booking.auth.service;

import com.example.booking.auth.dto.*;
import com.example.booking.auth.entity.AppUser;
import com.example.booking.auth.entity.RefreshToken;
import com.example.booking.auth.entity.enums.OtpPurpose;
import com.example.booking.auth.entity.enums.UserRole;
import com.example.booking.auth.entity.enums.UserStatus;
import com.example.booking.auth.repository.AppUserRepository;
import com.example.booking.auth.repository.RefreshTokenRepository;
import com.example.booking.common.exception.AppException;
import com.example.booking.common.exception.ErrorCode;
import com.example.booking.common.util.HashUtils;
import com.example.booking.security.JwtProperties;
import com.example.booking.security.JwtService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private AppUserRepository appUserRepository;

    @Mock
    private RefreshTokenRepository refreshTokenRepository;

    @Mock
    private OtpService otpService;

    private PasswordEncoder passwordEncoder;
    private JwtService jwtService;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        passwordEncoder = new BCryptPasswordEncoder();
        JwtProperties properties = new JwtProperties(
                "unit-test-secret-key-with-at-least-256-bits-length-1234567890",
                900_000L,
                7L
        );
        jwtService = new JwtService(properties);
        authService = new AuthService(
                appUserRepository,
                refreshTokenRepository,
                otpService,
                passwordEncoder,
                jwtService,
                properties
        );
    }

    @Test
    void register_newCustomer_createsUserAndIssuesOtp() {
        RegisterRequest req = new RegisterRequest("User@Example.com", "Password123", "Nguyen Van A", "0901234567");
        when(appUserRepository.existsByEmailIgnoreCase("user@example.com")).thenReturn(false);
        when(appUserRepository.save(any(AppUser.class))).thenAnswer(inv -> {
            AppUser u = inv.getArgument(0);
            u.setId(UUID.randomUUID());
            return u;
        });

        UserProfileResponse res = authService.register(req);

        assertThat(res.email()).isEqualTo("user@example.com");
        assertThat(res.role()).isEqualTo(UserRole.CUSTOMER);
        verify(otpService).issueOtp("user@example.com", OtpPurpose.REGISTER);
    }

    @Test
    void register_duplicateEmail_throwsConflict() {
        when(appUserRepository.existsByEmailIgnoreCase("dup@example.com")).thenReturn(true);

        assertThatThrownBy(() -> authService.register(
                new RegisterRequest("dup@example.com", "Password123", "Test", null)))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.EMAIL_ALREADY_EXISTS);
    }

    @Test
    void login_lockedAccount_throwsAccountLocked() {
        AppUser locked = AppUser.builder()
                .id(UUID.randomUUID())
                .email("locked@example.com")
                .passwordHash(passwordEncoder.encode("Password123"))
                .fullName("Locked User")
                .role(UserRole.CUSTOMER)
                .status(UserStatus.LOCKED)
                .build();
        when(appUserRepository.findByEmailIgnoreCase("locked@example.com")).thenReturn(Optional.of(locked));

        assertThatThrownBy(() -> authService.login(new LoginRequest("locked@example.com", "Password123"), "JUnit"))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.ACCOUNT_LOCKED);
    }

    @Test
    void refresh_validToken_rotatesTokenAndReturnsNewPair() {
        AppUser user = AppUser.builder()
                .id(UUID.randomUUID())
                .email("user@example.com")
                .passwordHash("hash")
                .fullName("User")
                .role(UserRole.CUSTOMER)
                .status(UserStatus.ACTIVE)
                .build();
        String rawToken = "raw-refresh-token";
        RefreshToken stored = RefreshToken.builder()
                .id(UUID.randomUUID())
                .user(user)
                .tokenHash(HashUtils.sha256Hex(rawToken))
                .expiresAt(Instant.now().plus(1, ChronoUnit.DAYS))
                .build();
        when(refreshTokenRepository.findByTokenHashWithUser(HashUtils.sha256Hex(rawToken)))
                .thenReturn(Optional.of(stored));

        AuthResponse res = authService.refresh(new RefreshTokenRequest(rawToken), "JUnit");

        assertThat(stored.getRevokedAt()).isNotNull();
        assertThat(res.accessToken()).isNotBlank();
        assertThat(res.refreshToken()).isNotBlank().isNotEqualTo(rawToken);
    }

    @Test
    void resetPassword_validOtp_revokesAllActiveRefreshTokens() {
        UUID userId = UUID.randomUUID();
        AppUser user = AppUser.builder()
                .id(userId)
                .email("user@example.com")
                .passwordHash("old")
                .fullName("User")
                .role(UserRole.CUSTOMER)
                .status(UserStatus.ACTIVE)
                .build();
        when(appUserRepository.findByEmailIgnoreCase("user@example.com")).thenReturn(Optional.of(user));

        authService.resetPassword(new ResetPasswordRequest("user@example.com", "123456", "NewPass123"));

        verify(otpService).verifyOtp("user@example.com", OtpPurpose.PASSWORD_RESET, "123456");
        verify(refreshTokenRepository).revokeAllActiveByUserId(eq(userId), any(Instant.class));
    }
}
