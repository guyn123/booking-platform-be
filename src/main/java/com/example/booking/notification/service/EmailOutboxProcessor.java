package com.example.booking.notification.service;

import com.example.booking.notification.config.MailProperties;
import com.example.booking.notification.entity.EmailOutbox;
import com.example.booking.notification.entity.enums.EmailStatus;
import com.example.booking.notification.repository.EmailOutboxRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * Worker nền theo mẫu Transactional Outbox: định kỳ quét các bản ghi {@code email_outbox}
 * đang {@code PENDING} tới hạn {@code next_attempt_at}, kết xuất HTML và gửi qua SMTP/log,
 * tự động thử lại theo cơ chế exponential backoff khi gặp lỗi tạm thời.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EmailOutboxProcessor {

    private static final int MAX_ERROR_LENGTH = 1000;

    private final EmailOutboxRepository emailOutboxRepository;
    private final EmailTemplateRenderer templateRenderer;
    private final EmailDispatcher emailDispatcher;
    private final MailProperties mailProperties;
    private final Clock clock;

    @Scheduled(fixedDelayString = "${app.mail.outbox-poll-interval-ms:5000}")
    public void scheduledPoll() {
        if (!mailProperties.outboxEnabled()) {
            return;
        }
        int processed = processPendingBatch();
        if (processed > 0) {
            log.debug("EmailOutboxProcessor processed {} due emails", processed);
        }
    }

    @Transactional
    public int processPendingBatch() {
        Instant now = Instant.now(clock);
        List<EmailOutbox> dueEmails = emailOutboxRepository.findDueByStatus(
                EmailStatus.PENDING,
                now,
                PageRequest.of(0, mailProperties.outboxBatchSize())
        );

        int processed = 0;
        for (EmailOutbox outbox : dueEmails) {
            processSingle(outbox, now);
            processed++;
        }
        return processed;
    }

    private void processSingle(EmailOutbox outbox, Instant now) {
        short nextAttempts = (short) (outbox.getAttempts() + 1);
        outbox.setAttempts(nextAttempts);

        try {
            EmailTemplateRenderer.RenderedEmail rendered = templateRenderer.render(outbox);
            emailDispatcher.dispatch(rendered);

            outbox.setStatus(EmailStatus.SENT);
            outbox.setSentAt(now);
            outbox.setLastError(null);
            emailOutboxRepository.save(outbox);
        } catch (Exception ex) {
            String message = truncateError(ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName());
            outbox.setLastError(message);

            if (nextAttempts >= mailProperties.outboxMaxAttempts()) {
                outbox.setStatus(EmailStatus.FAILED);
                log.error("Email outbox {} permanently FAILED after {} attempts to {}: {}",
                        outbox.getId(), nextAttempts, outbox.getToEmail(), message);
            } else {
                long backoffSeconds = calculateBackoffSeconds(nextAttempts);
                outbox.setStatus(EmailStatus.PENDING);
                outbox.setNextAttemptAt(now.plusSeconds(backoffSeconds));
                log.warn("Email outbox {} attempt {}/{} failed for {}; retrying in {}s: {}",
                        outbox.getId(), nextAttempts, mailProperties.outboxMaxAttempts(),
                        outbox.getToEmail(), backoffSeconds, message);
            }
            emailOutboxRepository.save(outbox);
        }
    }

    long calculateBackoffSeconds(short attemptNumber) {
        int exponent = Math.max(0, Math.min(attemptNumber - 1, 10));
        return mailProperties.outboxBaseRetrySeconds() * (1L << exponent);
    }

    private static String truncateError(String raw) {
        if (raw == null) return "Unknown mail error";
        return raw.length() <= MAX_ERROR_LENGTH ? raw : raw.substring(0, MAX_ERROR_LENGTH);
    }
}
