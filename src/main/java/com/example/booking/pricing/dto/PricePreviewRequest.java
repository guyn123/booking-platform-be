package com.example.booking.pricing.dto;

import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

public record PricePreviewRequest(
        @NotNull(message = "Tài nguyên không được để trống")
        UUID resourceId,

        @NotNull(message = "Ngày đặt không được để trống")
        LocalDate date,

        @NotNull(message = "Giờ bắt đầu không được để trống")
        LocalTime startTime,

        @NotNull(message = "Giờ kết thúc không được để trống")
        LocalTime endTime
) {
}
