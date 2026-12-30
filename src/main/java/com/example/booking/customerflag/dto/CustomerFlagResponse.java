package com.example.booking.customerflag.dto;

import com.example.booking.customerflag.entity.CustomerFlag;
import com.example.booking.customerflag.entity.enums.CustomerFlagAction;

import java.time.Instant;
import java.util.UUID;

public record CustomerFlagResponse(
        UUID id,
        UUID tenantId,
        String email,
        String phone,
        CustomerFlagAction action,
        short noShowCount,
        String reason,
        UUID createdBy,
        Instant createdAt,
        Instant updatedAt
) {
    public static CustomerFlagResponse from(CustomerFlag flag) {
        return new CustomerFlagResponse(
                flag.getId(),
                flag.getTenantId(),
                flag.getEmail(),
                flag.getPhone(),
                flag.getAction(),
                flag.getNoShowCount(),
                flag.getReason(),
                flag.getCreatedBy(),
                flag.getCreatedAt(),
                flag.getUpdatedAt()
        );
    }
}
