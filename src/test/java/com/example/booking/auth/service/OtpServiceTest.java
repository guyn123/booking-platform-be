package com.example.booking.auth.service;

import com.example.booking.auth.entity.EmailOtp;
import com.example.booking.auth.entity.enums.OtpPurpose;
import com.example.booking.auth.repository.EmailOtpRepository;
import com.example.booking.common.exception.AppException;
import com.example.booking.common.exception.ErrorCode;
import com.example.booking.common.util.HashUtils;
import com.example.booking.notification.entity.EmailOutbox;
import com.example.booking.notification.repository.EmailOutboxRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OtpServiceTest {

    @Mock
    private EmailOtpRepository emailOtpRepository;

    @Mock
    private EmailOutboxRepository emailOutboxRepository;

    @InjectMocks
    private OtpService otpService;

    @Test
    void issueOtp_savesHashedOtpAndQueuesEmailOutbox() {
        otpService.issueOtp("User@Example.com", OtpPurpose.REGISTER);

        ArgumentCaptor<EmailOtp> otpCaptor = ArgumentCaptor.forClass(EmailOtp.class);
        verify(emailOtpRepository).save(otpCaptor.capture());
        assertThat(otpCaptor.getValue().getEmail()).isEqualTo("user@example.com");
        assertThat(otpCaptor.getValue().getCodeHash()).hasSize(64);

        ArgumentCaptor<EmailOutbox> outboxCaptor = ArgumentCaptor.forClass(EmailOutbox.class);
        verify(emailOutboxRepository).save(outboxCaptor.capture());
        assertThat(outboxCaptor.getValue().getTemplate()).isEqualTo("OTP_REGISTER");
        assertThat(outboxCaptor.getValue().getPayload()).containsKey("otp");
    }

    @Test
    void verifyOtp_validCode_marksConsumed() {
        EmailOtp otp = EmailOtp.builder()
                .email("user@example.com")
                .purpose(OtpPurpose.REGISTER)
                .codeHash(HashUtils.sha256Hex("123456"))
                .attempts((short) 0)
                .maxAttempts((short) 5)
                .expiresAt(Instant.now().plus(5, ChronoUnit.MINUTES))
                .build();
        when(emailOtpRepository.findTopByEmailIgnoreCaseAndPurposeAndConsumedAtIsNullOrderByCreatedAtDesc(
                "user@example.com", OtpPurpose.REGISTER))
                .thenReturn(Optional.of(otp));

        otpService.verifyOtp("user@example.com", OtpPurpose.REGISTER, "123456");

        assertThat(otp.getConsumedAt()).isNotNull();
        verify(emailOtpRepository).save(otp);
    }

    @Test
    void verifyOtp_wrongCode_incrementsAttemptsAndThrows() {
        EmailOtp otp = EmailOtp.builder()
                .email("user@example.com")
                .purpose(OtpPurpose.REGISTER)
                .codeHash(HashUtils.sha256Hex("123456"))
                .attempts((short) 1)
                .maxAttempts((short) 5)
                .expiresAt(Instant.now().plus(5, ChronoUnit.MINUTES))
                .build();
        when(emailOtpRepository.findTopByEmailIgnoreCaseAndPurposeAndConsumedAtIsNullOrderByCreatedAtDesc(
                "user@example.com", OtpPurpose.REGISTER))
                .thenReturn(Optional.of(otp));

        assertThatThrownBy(() -> otpService.verifyOtp("user@example.com", OtpPurpose.REGISTER, "999999"))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.OTP_INVALID);

        assertThat(otp.getAttempts()).isEqualTo((short) 2);
        verify(emailOtpRepository).save(any(EmailOtp.class));
    }

    @Test
    void verifyOtp_expired_throwsOtpExpired() {
        EmailOtp otp = EmailOtp.builder()
                .email("user@example.com")
                .purpose(OtpPurpose.REGISTER)
                .codeHash(HashUtils.sha256Hex("123456"))
                .expiresAt(Instant.now().minus(1, ChronoUnit.MINUTES))
                .build();
        when(emailOtpRepository.findTopByEmailIgnoreCaseAndPurposeAndConsumedAtIsNullOrderByCreatedAtDesc(
                "user@example.com", OtpPurpose.REGISTER))
                .thenReturn(Optional.of(otp));

        assertThatThrownBy(() -> otpService.verifyOtp("user@example.com", OtpPurpose.REGISTER, "123456"))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.OTP_EXPIRED);
    }
}
