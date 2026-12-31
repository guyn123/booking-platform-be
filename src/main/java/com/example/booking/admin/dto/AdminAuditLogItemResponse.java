package com.example.booking.admin.dto;

import com.example.booking.audit.entity.AuditLog;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record AdminAuditLogItemResponse(
        Long id,
        UUID tenantId,
        String tenantName,
        UUID actorUserId,
        String actorName,
        String actorEmail,
        String actorRole,
        String action,
        String targetType,
        String targetId,
        Map<String, Object> detail,
        String ip,
        Instant createdAt
) {
    public static AdminAuditLogItemResponse from(
            AuditLog log,
            String tenantName,
            String actorName,
            String actorEmail
    ) {
        return new AdminAuditLogItemResponse(
                log.getId(),
                log.getTenantId(),
                tenantName,
                log.getActorUserId(),
                actorName,
                actorEmail,
                log.getActorRole(),
                log.getAction(),
                log.getTargetType(),
                log.getTargetId(),
                log.getDetail() == null ? Map.of() : log.getDetail(),
                log.getIp(),
                log.getCreatedAt()
        );
    }
}
