package com.example.booking.admin.dto;

import java.util.List;

public record AdminAuditLogPageResponse(
        List<AdminAuditLogItemResponse> items,
        int page,
        int size,
        long totalItems,
        int totalPages,
        List<String> availableActions,
        List<String> availableTargetTypes
) {
}
