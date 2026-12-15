package com.example.booking.security;

import com.example.booking.auth.entity.enums.UserRole;
import com.example.booking.auth.entity.enums.UserStatus;
import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private JwtService jwtService;

    @BeforeEach
    void setUp() {
        JwtProperties properties = new JwtProperties(
                "unit-test-secret-key-with-at-least-256-bits-length-1234567890",
                900_000L,
                7L
        );
        jwtService = new JwtService(properties);
    }

    @Test
    void generateAndParseToken_withTenant_preservesClaims() {
        UUID userId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();
        UserPrincipal principal = new UserPrincipal(
                userId, tenantId, "owner@example.com", UserRole.OWNER, UserStatus.ACTIVE
        );

        String token = jwtService.generateAccessToken(principal);
        UserPrincipal parsed = jwtService.parsePrincipal(token);

        assertThat(parsed.getId()).isEqualTo(userId);
        assertThat(parsed.getTenantId()).isEqualTo(tenantId);
        assertThat(parsed.getEmail()).isEqualTo("owner@example.com");
        assertThat(parsed.getRole()).isEqualTo(UserRole.OWNER);
    }

    @Test
    void parsePrincipal_tamperedToken_throwsJwtException() {
        UserPrincipal principal = new UserPrincipal(
                UUID.randomUUID(), null, "cust@example.com", UserRole.CUSTOMER, UserStatus.ACTIVE
        );
        String token = jwtService.generateAccessToken(principal) + "tamper";

        assertThatThrownBy(() -> jwtService.parsePrincipal(token))
                .isInstanceOf(JwtException.class);
    }
}
