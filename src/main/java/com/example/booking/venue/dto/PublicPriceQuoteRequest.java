package com.example.booking.venue.dto;

import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

public record PublicPriceQuoteRequest(
        @NotNull(message = "resourceId không được để trống")
        UUID resourceId,
        @NotNull(message = "Ngày đặt không được để trống")
        LocalDate date,
        @NotNull(message = "Giờ bắt đầu không được để trống")
        LocalTime startTime,
        @NotNull(message = "Giờ kết thúc không được để trống")
        LocalTime endTime
) {
}
