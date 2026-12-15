package com.example.booking.auth.controller;

import com.example.booking.auth.dto.UserProfileResponse;
import com.example.booking.auth.entity.enums.UserRole;
import com.example.booking.auth.entity.enums.UserStatus;
import com.example.booking.auth.service.AuthService;
import com.example.booking.common.exception.GlobalExceptionHandler;
import com.example.booking.security.JwtProperties;
import com.example.booking.security.JwtService;
import com.example.booking.security.SecurityConfig;
import com.example.booking.security.UserPrincipal;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AuthController.class)
@Import({SecurityConfig.class, JwtService.class, GlobalExceptionHandler.class})
@TestPropertySource(properties = {
        "app.jwt.secret=slice-test-secret-key-with-at-least-256-bits-length-1234567890",
        "app.jwt.access-expiration-ms=900000",
        "app.jwt.refresh-expiration-days=7"
})
class AuthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @MockitoBean
    private AuthService authService;

    @Test
    void register_validPayload_returns201() throws Exception {
        UUID userId = UUID.randomUUID();
        when(authService.register(any())).thenReturn(new UserProfileResponse(
                userId, null, "test@example.com", "Test User", null,
                UserRole.CUSTOMER, UserStatus.ACTIVE, null, null
        ));

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "test@example.com",
                                  "password": "Password123",
                                  "fullName": "Test User"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.email").value("test@example.com"));
    }

    @Test
    void register_invalidPayload_returns400ValidationError() throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "not-an-email",
                                  "password": "123",
                                  "fullName": ""
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.data.email").exists())
                .andExpect(jsonPath("$.data.password").exists());
    }

    @Test
    void me_withoutToken_returns401() throws Exception {
        mockMvc.perform(get("/api/v1/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void me_withValidBearerToken_returns200() throws Exception {
        UUID userId = UUID.randomUUID();
        String token = jwtService.generateAccessToken(new UserPrincipal(
                userId, null, "me@example.com", UserRole.CUSTOMER, UserStatus.ACTIVE
        ));
        when(authService.getCurrentUser(userId)).thenReturn(new UserProfileResponse(
                userId, null, "me@example.com", "Me", null,
                UserRole.CUSTOMER, UserStatus.ACTIVE, null, null
        ));

        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.email").value("me@example.com"));
    }
}
