package com.example.booking.auth.service;

import com.example.booking.auth.entity.EmailOtp;
import com.example.booking.auth.entity.enums.OtpPurpose;
import com.example.booking.auth.repository.EmailOtpRepository;
import com.example.booking.common.exception.AppException;
import com.example.booking.common.exception.ErrorCode;
import com.example.booking.common.util.HashUtils;
import com.example.booking.notification.entity.EmailOutbox;
import com.example.booking.notification.repository.EmailOutboxRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;

/**
 * Dịch vụ cấp phát và xác thực mã OTP qua email.
 */
@Service
@RequiredArgsConstructor
public class OtpService {

    private final EmailOtpRepository emailOtpRepository;
    private final EmailOutboxRepository emailOutboxRepository;

    @Value("${app.otp.expiration-minutes:10}")
    private int expirationMinutes = 10;

    @Value("${app.otp.max-attempts:5}")
    private short maxAttempts = 5;

    @Transactional
    public void issueOtp(String email, OtpPurpose purpose) {
        String rawCode = HashUtils.generateNumericOtp(6);
        Instant now = Instant.now();

        EmailOtp otp = EmailOtp.builder()
                .email(email.trim().toLowerCase())
                .purpose(purpose)
                .codeHash(HashUtils.sha256Hex(rawCode))
                .maxAttempts(maxAttempts)
                .expiresAt(now.plus(expirationMinutes, ChronoUnit.MINUTES))
                .createdAt(now)
                .build();
        emailOtpRepository.save(otp);

        EmailOutbox outbox = EmailOutbox.builder()
                .toEmail(otp.getEmail())
                .template("OTP_" + purpose.name())
                .subject(resolveSubject(purpose))
                .payload(Map.of(
                        "otp", rawCode,
                        "purpose", purpose.name(),
                        "expiresMinutes", expirationMinutes
                ))
                .build();
        emailOutboxRepository.save(outbox);
    }

    private static String resolveSubject(OtpPurpose purpose) {
        return switch (purpose) {
            case REGISTER -> "[ĐặtChỗ] Mã OTP xác thực tài khoản";
            case PASSWORD_RESET -> "[ĐặtChỗ] Mã OTP đặt lại mật khẩu";
            case BOOKING_CONFIRM -> "[ĐặtChỗ] Mã OTP xác nhận đặt chỗ";
        };
    }

    @Transactional(noRollbackFor = AppException.class)
    public void verifyOtp(String email, OtpPurpose purpose, String rawCode) {
        EmailOtp otp = emailOtpRepository
                .findTopByEmailIgnoreCaseAndPurposeAndConsumedAtIsNullOrderByCreatedAtDesc(
                        email.trim(), purpose
                )
                .orElseThrow(() -> new AppException(ErrorCode.OTP_NOT_FOUND));

        Instant now = Instant.now();
        if (!otp.getExpiresAt().isAfter(now)) {
            throw new AppException(ErrorCode.OTP_EXPIRED);
        }
        if (otp.getAttempts() >= otp.getMaxAttempts()) {
            throw new AppException(ErrorCode.OTP_MAX_ATTEMPTS);
        }

        String candidateHash = HashUtils.sha256Hex(rawCode);
        if (!candidateHash.equals(otp.getCodeHash())) {
            otp.setAttempts((short) (otp.getAttempts() + 1));
            emailOtpRepository.save(otp);
            throw new AppException(ErrorCode.OTP_INVALID);
        }

        otp.setConsumedAt(now);
        emailOtpRepository.save(otp);
    }
}
