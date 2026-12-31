package com.example.booking.auth;

import com.example.booking.auth.repository.AppUserRepository;
import com.example.booking.auth.repository.EmailOtpRepository;
import com.example.booking.auth.repository.RefreshTokenRepository;
import com.example.booking.notification.entity.EmailOutbox;
import com.example.booking.notification.entity.enums.EmailStatus;
import com.example.booking.notification.repository.EmailOutboxRepository;
import com.example.booking.notification.service.EmailOutboxProcessor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "app.auth.require-email-verified=true",
        "app.mail.mode=log",
        "app.mail.outbox-enabled=true"
})
class MandatoryRegistrationOtpIntegrationTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private AppUserRepository appUserRepository;
    @Autowired
    private RefreshTokenRepository refreshTokenRepository;
    @Autowired
    private EmailOtpRepository emailOtpRepository;
    @Autowired
    private EmailOutboxRepository emailOutboxRepository;
    @Autowired
    private EmailOutboxProcessor emailOutboxProcessor;

    @BeforeEach
    void setUp() {
        cleanAll();
    }

    @AfterEach
    void tearDown() {
        cleanAll();
    }

    private void cleanAll() {
        refreshTokenRepository.deleteAll();
        emailOtpRepository.deleteAll();
        emailOutboxRepository.deleteAll();
        appUserRepository.deleteAll();
    }

    @Test
    void registrationFlow_requiresOtpVerificationBeforeLoginAndSupportsResendAndPasswordReset() throws Exception {
        String email = "otp-required@datcho.vn";

        // 1. Register -> enqueues OTP_REGISTER in email_outbox
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "%s",
                                  "password": "Password123!",
                                  "fullName": "Người Dùng OTP"
                                }
                                """.formatted(email)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.emailVerifiedAt").doesNotExist());

        // Process outbox batch -> marks OTP_REGISTER SENT
        int sentCount = emailOutboxProcessor.processPendingBatch();
        assertThat(sentCount).isEqualTo(1);
        List<EmailOutbox> firstOutbox = emailOutboxRepository.findAllByToEmailIgnoreCaseOrderByCreatedAtDesc(email);
        assertThat(firstOutbox).hasSize(1);
        assertThat(firstOutbox.get(0).getStatus()).isEqualTo(EmailStatus.SENT);
        assertThat(firstOutbox.get(0).getSentAt()).isNotNull();

        // 2. Login BEFORE OTP verification -> 403 EMAIL_NOT_VERIFIED
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "Password123!"}
                                """.formatted(email)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("EMAIL_NOT_VERIFIED"));

        // 3. Resend verification OTP -> enqueues a fresh 6-digit OTP
        mockMvc.perform(post("/api/v1/auth/resend-verification-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\": \"" + email + "\"}"))
                .andExpect(status().isOk());

        emailOutboxProcessor.processPendingBatch();
        List<EmailOutbox> afterResend = emailOutboxRepository.findAllByToEmailIgnoreCaseOrderByCreatedAtDesc(email);
        assertThat(afterResend).hasSize(2);
        String latestOtp = String.valueOf(afterResend.get(0).getPayload().get("otp"));
        assertThat(latestOtp).matches("^\\d{6}$");

        // 4. Verify with wrong OTP -> 400 OTP_INVALID
        String wrongOtp = latestOtp.equals("000000") ? "111111" : "000000";
        mockMvc.perform(post("/api/v1/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "otp": "%s"}
                                """.formatted(email, wrongOtp)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("OTP_INVALID"));

        // 5. Verify with valid OTP -> 200 OK
        mockMvc.perform(post("/api/v1/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "otp": "%s"}
                                """.formatted(email, latestOtp)))
                .andExpect(status().isOk());

        // 6. Login AFTER OTP verification -> 200 OK with verified timestamp
        MvcResult loginRes = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "Password123!"}
                                """.formatted(email)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.data.user.emailVerifiedAt").isNotEmpty())
                .andReturn();
        String oldRefreshToken = objectMapper.readTree(loginRes.getResponse().getContentAsString())
                .path("data").path("refreshToken").asText();

        // Resend for already-verified user does NOT create any extra outbox email (anti-spam + anti-enumeration)
        mockMvc.perform(post("/api/v1/auth/resend-verification-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\": \"" + email + "\"}"))
                .andExpect(status().isOk());
        assertThat(emailOutboxRepository.findAllByToEmailIgnoreCaseOrderByCreatedAtDesc(email)).hasSize(2);

        // 7. Forgot password -> Reset password via OTP -> revokes old refresh token
        mockMvc.perform(post("/api/v1/auth/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\": \"" + email + "\"}"))
                .andExpect(status().isOk());

        emailOutboxProcessor.processPendingBatch();
        List<EmailOutbox> afterForgot = emailOutboxRepository.findAllByToEmailIgnoreCaseOrderByCreatedAtDesc(email);
        assertThat(afterForgot).hasSize(3);
        assertThat(afterForgot.get(0).getTemplate()).isEqualTo("OTP_PASSWORD_RESET");
        assertThat(afterForgot.get(0).getStatus()).isEqualTo(EmailStatus.SENT);
        String resetOtp = String.valueOf(afterForgot.get(0).getPayload().get("otp"));

        mockMvc.perform(post("/api/v1/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "%s",
                                  "otp": "%s",
                                  "newPassword": "NewPassword456!"
                                }
                                """.formatted(email, resetOtp)))
                .andExpect(status().isOk());

        // Old refresh token is revoked
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\": \"" + oldRefreshToken + "\"}"))
                .andExpect(status().isUnauthorized());

        // Login succeeds with new password
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "NewPassword456!"}
                                """.formatted(email)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty());
    }
}
