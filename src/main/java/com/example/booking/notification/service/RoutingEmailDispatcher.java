package com.example.booking.notification.service;

import com.example.booking.notification.config.MailProperties;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/**
 * Bộ điều phối gửi email: dùng {@link JavaMailSender} khi {@code app.mail.mode=smtp} và đã cấu hình
 * thông tin SMTP, hoặc tự động fallback sang chế độ log local an toàn khi chưa cấu hình credential.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RoutingEmailDispatcher implements EmailDispatcher {

    private final MailProperties mailProperties;
    private final ObjectProvider<JavaMailSender> mailSenderProvider;

    @Value("${spring.mail.username:}")
    private String smtpUsername;

    @Value("${spring.mail.password:}")
    private String smtpPassword;

    @Override
    public void dispatch(EmailTemplateRenderer.RenderedEmail email) {
        JavaMailSender mailSender = mailSenderProvider.getIfAvailable();
        boolean hasCredentials = smtpUsername != null && !smtpUsername.isBlank()
                && smtpPassword != null && !smtpPassword.isBlank();

        if (mailProperties.isSmtpMode() && mailSender != null && hasCredentials) {
            sendViaSmtp(mailSender, email);
            return;
        }

        if (mailProperties.isSmtpMode() && (!hasCredentials || mailSender == null)) {
            log.warn("[MAIL-FALLBACK] MAIL_MODE=smtp nhưng chưa điền MAIL_USERNAME / MAIL_PASSWORD trong .env; tạm chuyển sang in log local.");
        }
        log.info("[MAIL-LOG] To={} | Subject=\"{}\" | Body:\n{}", email.toEmail(), email.subject(), email.textBody());
    }

    private void sendViaSmtp(JavaMailSender mailSender, EmailTemplateRenderer.RenderedEmail email) {
        try {
            MimeMessage mimeMessage = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(
                    mimeMessage,
                    MimeMessageHelper.MULTIPART_MODE_MIXED_RELATED,
                    StandardCharsets.UTF_8.name()
            );
            String fromAddress = (mailProperties.fromAddress() == null
                    || mailProperties.fromAddress().isBlank()
                    || "no-reply@datcho.local".equalsIgnoreCase(mailProperties.fromAddress()))
                    ? smtpUsername.trim()
                    : mailProperties.fromAddress().trim();
            helper.setFrom(new InternetAddress(fromAddress, mailProperties.fromName(), StandardCharsets.UTF_8.name()));
            helper.setTo(email.toEmail());
            helper.setSubject(email.subject());
            helper.setText(email.textBody(), email.htmlBody());
            mailSender.send(mimeMessage);
            log.info("[MAIL-SMTP] Sent email to {} | subject=\"{}\"", email.toEmail(), email.subject());
        } catch (Exception ex) {
            throw new IllegalStateException("Gửi email SMTP thất bại: " + ex.getMessage(), ex);
        }
    }
}
