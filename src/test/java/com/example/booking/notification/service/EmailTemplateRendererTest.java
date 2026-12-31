package com.example.booking.notification.service;

import com.example.booking.notification.config.MailProperties;
import com.example.booking.notification.entity.EmailOutbox;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class EmailTemplateRendererTest {

    private EmailTemplateRenderer renderer;

    @BeforeEach
    void setUp() {
        MailProperties props = new MailProperties(
                "log", "no-reply@datcho.local", "ĐặtChỗ", "http://localhost:3000/",
                true, 5000L, 20, (short) 5, 30L
        );
        renderer = new EmailTemplateRenderer(props);
    }

    @Test
    void render_otpRegister_includesOtpCodeAndExpiry() {
        EmailOutbox outbox = EmailOutbox.builder()
                .toEmail("khach@example.com")
                .template("OTP_REGISTER")
                .subject("[ĐặtChỗ] Mã OTP xác thực tài khoản")
                .payload(Map.of("otp", "482910", "purpose", "REGISTER", "expiresMinutes", 10))
                .build();

        EmailTemplateRenderer.RenderedEmail email = renderer.render(outbox);

        assertThat(email.toEmail()).isEqualTo("khach@example.com");
        assertThat(email.subject()).contains("OTP");
        assertThat(email.htmlBody()).contains("482910").contains("10 phút");
        assertThat(email.textBody()).contains("482910");
    }

    @Test
    void render_bookingConfirmed_escapesHtmlAndFormatsVnd() {
        EmailOutbox outbox = EmailOutbox.builder()
                .toEmail("khach@example.com")
                .template("BOOKING_CONFIRMED")
                .subject("[ĐặtChỗ] Xác nhận đặt chỗ DC-TEST1234")
                .payload(Map.of(
                        "code", "DC-TEST1234",
                        "venueName", "Sân <script>alert(1)</script> FitZone",
                        "resourceName", "Sân 01",
                        "startAt", "2027-01-02T11:00:00Z",
                        "endAt", "2027-01-02T12:00:00Z",
                        "priceTotal", 120000,
                        "depositRequired", 36000
                ))
                .build();

        EmailTemplateRenderer.RenderedEmail email = renderer.render(outbox);

        assertThat(email.htmlBody())
                .contains("DC-TEST1234")
                .contains("18:00 – 19:00 ngày 02/01/2027")
                .contains("&lt;script&gt;alert(1)&lt;/script&gt;")
                .doesNotContain("<script>");
    }

    @Test
    void render_staffInvitation_buildsAbsoluteFrontendUrl() {
        EmailOutbox outbox = EmailOutbox.builder()
                .toEmail("staff@example.com")
                .template("STAFF_INVITATION")
                .payload(Map.of(
                        "tenantName", "FitZone Arena",
                        "inviterName", "Nguyễn Chủ Sân",
                        "invitePath", "/accept-invite?token=abc123",
                        "expiresAt", "2027-01-10T10:00:00Z"
                ))
                .build();

        EmailTemplateRenderer.RenderedEmail email = renderer.render(outbox);

        assertThat(email.htmlBody())
                .contains("http://localhost:3000/accept-invite?token=abc123")
                .contains("FitZone Arena");
        assertThat(email.textBody()).contains("http://localhost:3000/accept-invite?token=abc123");
    }
}
