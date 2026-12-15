package com.example.booking.security;

import com.example.booking.auth.entity.enums.UserRole;
import com.example.booking.auth.entity.enums.UserStatus;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.UUID;

/**
 * Dịch vụ tạo và xác thực Access Token (JWT).
 */
@Service
public class JwtService {

    private final JwtProperties properties;
    private final SecretKey signingKey;

    public JwtService(JwtProperties properties) {
        this.properties = properties;
        this.signingKey = Keys.hmacShaKeyFor(properties.secret().getBytes(StandardCharsets.UTF_8));
    }

    public String generateAccessToken(UserPrincipal principal) {
        long now = System.currentTimeMillis();
        var builder = Jwts.builder()
                .subject(principal.getId().toString())
                .claim("email", principal.getEmail())
                .claim("role", principal.getRole().name())
                .issuedAt(new Date(now))
                .expiration(new Date(now + properties.accessExpirationMs()));

        if (principal.getTenantId() != null) {
            builder.claim("tenantId", principal.getTenantId().toString());
        }
        return builder.signWith(signingKey).compact();
    }

    public UserPrincipal parsePrincipal(String token) {
        Claims claims = Jwts.parser()
                .verifyWith(signingKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();

        UUID userId = UUID.fromString(claims.getSubject());
        String email = claims.get("email", String.class);
        UserRole role = UserRole.valueOf(claims.get("role", String.class));
        String tenantIdRaw = claims.get("tenantId", String.class);
        UUID tenantId = tenantIdRaw != null ? UUID.fromString(tenantIdRaw) : null;

        return new UserPrincipal(userId, tenantId, email, role, UserStatus.ACTIVE);
    }
}
