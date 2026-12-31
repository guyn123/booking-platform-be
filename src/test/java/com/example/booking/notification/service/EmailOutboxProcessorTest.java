package com.example.booking.notification.service;

import com.example.booking.notification.config.MailProperties;
import com.example.booking.notification.entity.EmailOutbox;
import com.example.booking.notification.entity.enums.EmailStatus;
import com.example.booking.notification.repository.EmailOutboxRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class EmailOutboxProcessorTest {

    private static final Instant NOW = Instant.parse("2027-01-01T06:00:00Z");

    @Mock
    private EmailOutboxRepository outboxRepository;

    @Mock
    private EmailDispatcher emailDispatcher;

    private EmailOutboxProcessor processor;

    @BeforeEach
    void setUp() {
        MailProperties props = new MailProperties(
                "log", "no-reply@datcho.local", "ĐặtChỗ", "http://localhost:3000",
                true, 5000L, 20, (short) 3, 30L
        );
        processor = new EmailOutboxProcessor(
                outboxRepository,
                new EmailTemplateRenderer(props),
                emailDispatcher,
                props,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void processPendingBatch_onSuccess_marksSentWithTimestamp() {
        EmailOutbox item = EmailOutbox.builder()
                .id(UUID.randomUUID())
                .toEmail("user@example.com")
                .template("OTP_REGISTER")
                .payload(Map.of("otp", "123456", "expiresMinutes", 10))
                .status(EmailStatus.PENDING)
                .attempts((short) 0)
                .nextAttemptAt(NOW.minusSeconds(5))
                .build();

        when(outboxRepository.findDueByStatus(eq(EmailStatus.PENDING), eq(NOW), any()))
                .thenReturn(List.of(item));

        int processed = processor.processPendingBatch();

        assertThat(processed).isEqualTo(1);
        assertThat(item.getStatus()).isEqualTo(EmailStatus.SENT);
        assertThat(item.getSentAt()).isEqualTo(NOW);
        assertThat(item.getAttempts()).isEqualTo((short) 1);
        assertThat(item.getLastError()).isNull();
        verify(emailDispatcher).dispatch(any(EmailTemplateRenderer.RenderedEmail.class));
        verify(outboxRepository).save(item);
    }

    @Test
    void processPendingBatch_onTransientFailure_schedulesExponentialBackoff() {
        EmailOutbox item = EmailOutbox.builder()
                .id(UUID.randomUUID())
                .toEmail("user@example.com")
                .template("OTP_REGISTER")
                .payload(Map.of("otp", "654321"))
                .status(EmailStatus.PENDING)
                .attempts((short) 1) // 2nd attempt -> backoff = 30 * 2^1 = 60s
                .nextAttemptAt(NOW)
                .build();

        when(outboxRepository.findDueByStatus(eq(EmailStatus.PENDING), eq(NOW), any()))
                .thenReturn(List.of(item));
        doThrow(new IllegalStateException("SMTP timeout")).when(emailDispatcher).dispatch(any());

        processor.processPendingBatch();

        assertThat(item.getStatus()).isEqualTo(EmailStatus.PENDING);
        assertThat(item.getAttempts()).isEqualTo((short) 2);
        assertThat(item.getNextAttemptAt()).isEqualTo(NOW.plusSeconds(60));
        assertThat(item.getLastError()).contains("SMTP timeout");
        assertThat(item.getSentAt()).isNull();
    }

    @Test
    void processPendingBatch_onMaxAttemptsExceeded_marksPermanentlyFailed() {
        EmailOutbox item = EmailOutbox.builder()
                .id(UUID.randomUUID())
                .toEmail("user@example.com")
                .template("OTP_REGISTER")
                .payload(Map.of("otp", "654321"))
                .status(EmailStatus.PENDING)
                .attempts((short) 2) // 3rd attempt hits maxAttempts=3
                .nextAttemptAt(NOW)
                .build();

        when(outboxRepository.findDueByStatus(eq(EmailStatus.PENDING), eq(NOW), any()))
                .thenReturn(List.of(item));
        doThrow(new IllegalStateException("Authentication failed")).when(emailDispatcher).dispatch(any());

        processor.processPendingBatch();

        assertThat(item.getStatus()).isEqualTo(EmailStatus.FAILED);
        assertThat(item.getAttempts()).isEqualTo((short) 3);
        assertThat(item.getLastError()).contains("Authentication failed");
    }
}
