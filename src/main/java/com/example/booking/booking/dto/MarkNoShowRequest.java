package com.example.booking.booking.dto;

import com.example.booking.customerflag.entity.enums.CustomerFlagAction;
import jakarta.validation.constraints.Size;

public record MarkNoShowRequest(
        @Size(max = 500, message = "Ghi chú vắng mặt tối đa 500 ký tự")
        String reason,

        Boolean flagCustomer,

        CustomerFlagAction flagAction
) {
}
