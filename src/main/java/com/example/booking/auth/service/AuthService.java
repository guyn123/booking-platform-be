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
import com.example.booking.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * Xử lý nghiệp vụ đăng ký, xác thực email, đăng nhập, refresh token và đặt lại mật khẩu.
 */
@Service
@RequiredArgsConstructor
public class AuthService {

    private final AppUserRepository appUserRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final OtpService otpService;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final JwtProperties jwtProperties;

    @Value("${app.auth.require-email-verified:false}")
    private boolean requireEmailVerified = false;

    void setRequireEmailVerified(boolean requireEmailVerified) {
        this.requireEmailVerified = requireEmailVerified;
    }

    @Transactional
    public UserProfileResponse register(RegisterRequest request) {
        String normalizedEmail = request.email().trim().toLowerCase();
        if (appUserRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new AppException(ErrorCode.EMAIL_ALREADY_EXISTS);
        }

        AppUser user = AppUser.builder()
                .email(normalizedEmail)
                .passwordHash(passwordEncoder.encode(request.password()))
                .fullName(request.fullName().trim())
                .phone(request.phone() != null ? request.phone().trim() : null)
                .role(UserRole.CUSTOMER)
                .status(UserStatus.ACTIVE)
                .build();

        AppUser saved = appUserRepository.save(user);
        otpService.issueOtp(saved.getEmail(), OtpPurpose.REGISTER);
        return UserProfileResponse.from(saved);
    }

    @Transactional
    public void verifyEmail(VerifyEmailRequest request) {
        AppUser user = appUserRepository.findByEmailIgnoreCase(request.email().trim())
                .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_FOUND));

        otpService.verifyOtp(user.getEmail(), OtpPurpose.REGISTER, request.otp());
        user.setEmailVerifiedAt(Instant.now());
        appUserRepository.save(user);
    }

    @Transactional
    public void resendVerificationOtp(ResendVerificationOtpRequest request) {
        appUserRepository.findByEmailIgnoreCase(request.email().trim())
                .filter(user -> user.getStatus() == UserStatus.ACTIVE && user.getEmailVerifiedAt() == null)
                .ifPresent(user -> otpService.issueOtp(user.getEmail(), OtpPurpose.REGISTER));
    }

    @Transactional
    public AuthResponse login(LoginRequest request, String userAgent) {
        AppUser user = appUserRepository.findByEmailIgnoreCase(request.email().trim())
                .orElseThrow(() -> new AppException(ErrorCode.INVALID_CREDENTIALS));

        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new AppException(ErrorCode.INVALID_CREDENTIALS);
        }
        if (user.getStatus() == UserStatus.LOCKED) {
            throw new AppException(ErrorCode.ACCOUNT_LOCKED);
        }
        if (requireEmailVerified && user.getEmailVerifiedAt() == null) {
            throw new AppException(
                    ErrorCode.EMAIL_NOT_VERIFIED,
                    "Email chưa được xác thực. Vui lòng nhập mã OTP đã gửi tới hộp thư của bạn"
            );
        }

        user.setLastLoginAt(Instant.now());
        appUserRepository.save(user);

        return issueTokens(user, userAgent);
    }

    @Transactional
    public AuthResponse refresh(RefreshTokenRequest request, String userAgent) {
        String tokenHash = HashUtils.sha256Hex(request.refreshToken());
        RefreshToken stored = refreshTokenRepository.findByTokenHashWithUser(tokenHash)
                .orElseThrow(() -> new AppException(ErrorCode.REFRESH_TOKEN_INVALID));

        Instant now = Instant.now();
        if (stored.isRevoked() || stored.isExpired(now)) {
            throw new AppException(ErrorCode.REFRESH_TOKEN_EXPIRED);
        }

        AppUser user = stored.getUser();
        if (user.getStatus() == UserStatus.LOCKED) {
            throw new AppException(ErrorCode.ACCOUNT_LOCKED);
        }

        // Refresh token rotation: thu hồi token cũ trước khi cấp token mới
        stored.setRevokedAt(now);
        refreshTokenRepository.save(stored);

        return issueTokens(user, userAgent);
    }

    @Transactional
    public void logout(RefreshTokenRequest request) {
        String tokenHash = HashUtils.sha256Hex(request.refreshToken());
        refreshTokenRepository.findByTokenHashWithUser(tokenHash).ifPresent(token -> {
            if (!token.isRevoked()) {
                token.setRevokedAt(Instant.now());
                refreshTokenRepository.save(token);
            }
        });
    }

    @Transactional
    public void forgotPassword(ForgotPasswordRequest request) {
        appUserRepository.findByEmailIgnoreCase(request.email().trim())
                .ifPresent(user -> otpService.issueOtp(user.getEmail(), OtpPurpose.PASSWORD_RESET));
    }

    @Transactional
    public void resetPassword(ResetPasswordRequest request) {
        AppUser user = appUserRepository.findByEmailIgnoreCase(request.email().trim())
                .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_FOUND));

        otpService.verifyOtp(user.getEmail(), OtpPurpose.PASSWORD_RESET, request.otp());

        Instant now = Instant.now();
        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        appUserRepository.save(user);
        refreshTokenRepository.revokeAllActiveByUserId(user.getId(), now);
    }

    @Transactional(readOnly = true)
    public UserProfileResponse getCurrentUser(UUID userId) {
        AppUser user = appUserRepository.findById(userId)
                .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_FOUND));
        return UserProfileResponse.from(user);
    }

    public AuthResponse issueSessionForUser(AppUser user, String userAgent) {
        return issueTokens(user, userAgent);
    }

    private AuthResponse issueTokens(AppUser user, String userAgent) {
        UserPrincipal principal = new UserPrincipal(
                user.getId(),
                user.getTenantId(),
                user.getEmail(),
                user.getRole(),
                user.getStatus()
        );
        String accessToken = jwtService.generateAccessToken(principal);
        String rawRefreshToken = HashUtils.generateSecureToken();

        Instant now = Instant.now();
        RefreshToken refreshToken = RefreshToken.builder()
                .user(user)
                .tokenHash(HashUtils.sha256Hex(rawRefreshToken))
                .expiresAt(now.plus(jwtProperties.refreshExpirationDays(), ChronoUnit.DAYS))
                .userAgent(userAgent)
                .createdAt(now)
                .build();
        refreshTokenRepository.save(refreshToken);

        return AuthResponse.bearer(
                accessToken,
                jwtProperties.accessExpirationMs(),
                rawRefreshToken,
                UserProfileResponse.from(user)
        );
    }
}
