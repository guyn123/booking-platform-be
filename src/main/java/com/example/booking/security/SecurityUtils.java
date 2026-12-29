package com.example.booking.security;

import com.example.booking.common.exception.AppException;
import com.example.booking.common.exception.ErrorCode;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Optional;
import java.util.UUID;

/**
 * Helper truy xuất thông tin người dùng hiện tại từ SecurityContext.
 */
public final class SecurityUtils {

    private SecurityUtils() {
    }

    public static Optional<UserPrincipal> getOptionalCurrentPrincipal() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof UserPrincipal principal)) {
            return Optional.empty();
        }
        return Optional.of(principal);
    }

    public static UserPrincipal getCurrentPrincipal() {
        return getOptionalCurrentPrincipal()
                .orElseThrow(() -> new AppException(ErrorCode.UNAUTHORIZED));
    }

    public static UUID getCurrentUserId() {
        return getCurrentPrincipal().getId();
    }

    public static UUID getCurrentTenantId() {
        return getCurrentPrincipal().getTenantId();
    }
}
