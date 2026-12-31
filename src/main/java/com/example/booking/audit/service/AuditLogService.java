package com.example.booking.audit.service;

import com.example.booking.audit.entity.AuditLog;
import com.example.booking.audit.repository.AuditLogRepository;
import com.example.booking.security.SecurityUtils;
import com.example.booking.security.UserPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.net.InetAddress;
import java.time.Clock;
import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Dịch vụ ghi nhận nhật ký kiểm toán ({@code audit_log}) trong cùng transaction nghiệp vụ.
 * Tự động trích xuất tác nhân hiện tại từ {@code SecurityContext} và địa chỉ IP hợp lệ (IPv4/IPv6).
 */
@Service
@RequiredArgsConstructor
public class AuditLogService {

    private static final Pattern IPV4_PATTERN = Pattern.compile(
            "^(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)(\\.(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)){3}$"
    );
    private static final Pattern IPV6_CHARS_PATTERN = Pattern.compile("^[0-9a-fA-F:.]+$");
    private static final List<String> FORBIDDEN_DETAIL_KEY_FRAGMENTS = List.of(
            "password", "secret", "token", "apikey", "api_key", "checksum"
    );

    private final AuditLogRepository auditLogRepository;
    private final Clock clock;

    /**
     * Ghi nhận sự kiện kiểm toán sử dụng tác nhân đang đăng nhập trong {@code SecurityContext}.
     */
    @Transactional
    public AuditLog record(
            UUID tenantId,
            String action,
            String targetType,
            String targetId,
            Map<String, Object> detail
    ) {
        Optional<UserPrincipal> principal = SecurityUtils.getOptionalCurrentPrincipal();
        UUID actorUserId = principal.map(UserPrincipal::getId).orElse(null);
        String actorRole = principal.map(p -> p.getRole().name()).orElse("SYSTEM");
        return record(tenantId, actorUserId, actorRole, action, targetType, targetId, detail);
    }

    /**
     * Ghi nhận sự kiện kiểm toán với tác nhân chỉ định rõ.
     */
    @Transactional
    public AuditLog record(
            UUID tenantId,
            UUID actorUserId,
            String actorRole,
            String action,
            String targetType,
            String targetId,
            Map<String, Object> detail
    ) {
        String normalizedAction = normalizeRequired(action, "UNKNOWN_ACTION");
        AuditLog entry = AuditLog.builder()
                .tenantId(tenantId)
                .actorUserId(actorUserId)
                .actorRole(trimToNull(actorRole))
                .action(normalizedAction)
                .targetType(trimToNull(targetType))
                .targetId(trimToNull(targetId))
                .detail(sanitizeDetail(detail))
                .ip(resolveCurrentClientIp())
                .createdAt(Instant.now(clock))
                .build();
        return auditLogRepository.save(entry);
    }

    public static String maskAccountNo(String rawAccountNo) {
        if (rawAccountNo == null || rawAccountNo.isBlank()) {
            return null;
        }
        String trimmed = rawAccountNo.trim();
        if (trimmed.length() <= 4) {
            return "****";
        }
        return "*".repeat(trimmed.length() - 4) + trimmed.substring(trimmed.length() - 4);
    }

    static String sanitizeIp(String rawIp) {
        if (rawIp == null || rawIp.isBlank()) {
            return null;
        }
        String candidate = rawIp.trim();
        int zoneIdx = candidate.indexOf('%');
        if (zoneIdx > 0) {
            candidate = candidate.substring(0, zoneIdx);
        }
        if (candidate.length() > 45) {
            return null;
        }
        if (IPV4_PATTERN.matcher(candidate).matches()) {
            return candidate;
        }
        if (candidate.contains(":") && IPV6_CHARS_PATTERN.matcher(candidate).matches()) {
            try {
                // Only called after strict literal character allowlist — cannot perform DNS lookup
                return InetAddress.getByName(candidate).getHostAddress();
            } catch (Exception ignored) {
                return null;
            }
        }
        return null;
    }

    private String resolveCurrentClientIp() {
        RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
        if (!(attrs instanceof ServletRequestAttributes servletAttrs)) {
            return null;
        }
        HttpServletRequest request = servletAttrs.getRequest();
        if (request == null) {
            return null;
        }
        return sanitizeIp(request.getRemoteAddr());
    }

    private Map<String, Object> sanitizeDetail(Map<String, Object> rawDetail) {
        if (rawDetail == null || rawDetail.isEmpty()) {
            return new LinkedHashMap<>();
        }
        Map<String, Object> safe = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : rawDetail.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) {
                continue;
            }
            String lowerKey = entry.getKey().toLowerCase(Locale.ROOT);
            boolean forbidden = FORBIDDEN_DETAIL_KEY_FRAGMENTS.stream().anyMatch(lowerKey::contains);
            if (!forbidden) {
                safe.put(entry.getKey(), entry.getValue());
            }
        }
        return safe;
    }

    private static String normalizeRequired(String value, String fallback) {
        String trimmed = trimToNull(value);
        return trimmed == null ? fallback : trimmed.toUpperCase(Locale.ROOT);
    }

    private static String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
