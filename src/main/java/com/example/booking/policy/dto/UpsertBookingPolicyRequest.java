package com.example.booking.policy.dto;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.util.Map;

public record UpsertBookingPolicyRequest(
        Boolean requireLogin,

        @Min(value = 1, message = "Thời gian giữ chỗ tối thiểu 1 phút")
        @Max(value = 60, message = "Thời gian giữ chỗ tối đa 60 phút")
        Short holdMinutes,

        @Positive(message = "Thời lượng đặt tối thiểu phải lớn hơn 0")
        Short minDurationMinutes,

        @Positive(message = "Thời lượng đặt tối đa phải lớn hơn 0")
        Short maxDurationMinutes,

        @DecimalMin(value = "0.5", message = "Giới hạn giờ mỗi tuần phải lớn hơn 0")
        @DecimalMax(value = "168.0", message = "Giới hạn giờ mỗi tuần tối đa 168 giờ")
        BigDecimal maxHoursPerWeek,

        @Min(value = 0, message = "Thời gian đặt trước tối thiểu không được âm")
        Integer minAdvanceMinutes,

        @Min(value = 1, message = "Số ngày đặt trước tối đa phải lớn hơn 0")
        @Max(value = 365, message = "Số ngày đặt trước tối đa là 365 ngày")
        Integer maxAdvanceDays,

        @Min(value = 0, message = "Số giờ hủy miễn phí không được âm")
        Integer freeCancelHours,

        @Min(value = 0, message = "Tỷ lệ đặt cọc phải từ 0 đến 100%")
        @Max(value = 100, message = "Tỷ lệ đặt cọc phải từ 0 đến 100%")
        Short depositPercent,

        Map<String, Object> extra
) {
}
