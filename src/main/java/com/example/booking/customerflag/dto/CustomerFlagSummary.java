package com.example.booking.customerflag.dto;

import com.example.booking.customerflag.entity.CustomerFlag;
import com.example.booking.customerflag.entity.enums.CustomerFlagAction;

import java.util.UUID;

public record CustomerFlagSummary(
        UUID id,
        CustomerFlagAction action,
        short noShowCount,
        String reason
) {
    public static CustomerFlagSummary from(CustomerFlag flag) {
        return new CustomerFlagSummary(
                flag.getId(),
                flag.getAction(),
                flag.getNoShowCount(),
                flag.getReason()
        );
    }
}
