package com.example.booking.pricing.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

public record CreatePricingRuleRequest(
        UUID resourceTypeId,
        UUID resourceId,

        @NotBlank(message = "Tên quy tắc giá không được để trống")
        @Size(max = 120, message = "Tên quy tắc giá tối đa 120 ký tự")
        String name,

        List<Short> daysOfWeek,

        @NotNull(message = "Giờ bắt đầu không được để trống")
        LocalTime startTime,

        @NotNull(message = "Giờ kết thúc không được để trống")
        LocalTime endTime,

        @NotNull(message = "Đơn giá mỗi giờ không được để trống")
        @Min(value = 0, message = "Đơn giá mỗi giờ không được âm")
        Long pricePerHour,

        Integer priority,
        LocalDate validFrom,
        LocalDate validTo,
        Boolean active
) {
}
