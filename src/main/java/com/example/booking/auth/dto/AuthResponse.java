package com.example.booking.auth.dto;

public record AuthResponse(
        String tokenType,
        String accessToken,
        long expiresInMs,
        String refreshToken,
        UserProfileResponse user
) {
    public static AuthResponse bearer(
            String accessToken,
            long expiresInMs,
            String refreshToken,
            UserProfileResponse user
    ) {
        return new AuthResponse("Bearer", accessToken, expiresInMs, refreshToken, user);
    }
}
