package com.example.booking.venue.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.time.LocalTime;

public record OpeningHoursItemRequest(
        @NotNull(message = "Thứ trong tuần không được để trống")
        @Min(value = 1, message = "Thứ trong tuần phải từ 1 (Thứ 2) đến 7 (Chủ nhật)")
        @Max(value = 7, message = "Thứ trong tuần phải từ 1 (Thứ 2) đến 7 (Chủ nhật)")
        Short dayOfWeek,

        @NotNull(message = "Giờ mở cửa không được để trống")
        LocalTime openTime,

        @NotNull(message = "Giờ đóng cửa không được để trống")
        LocalTime closeTime
) {
}
