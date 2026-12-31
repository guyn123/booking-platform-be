package com.example.booking.admin.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CreateAdminPlanRequest(
        @NotBlank(message = "Mã gói dịch vụ không được để trống")
        @Size(min = 2, max = 32, message = "Mã gói phải từ 2 đến 32 ký tự")
        String code,

        @NotBlank(message = "Tên gói dịch vụ không được để trống")
        @Size(max = 100, message = "Tên gói tối đa 100 ký tự")
        String name,

        @Min(value = 1, message = "Số tài nguyên tối đa phải lớn hơn 0 (hoặc để trống cho không giới hạn)")
        Integer maxResources,

        @NotNull(message = "Vui lòng chọn quyền xem báo cáo")
        Boolean hasReports,

        @NotNull(message = "Giá gói mỗi tháng không được để trống")
        @Min(value = 0, message = "Giá gói mỗi tháng không được âm")
        Long priceVndPerMonth,

        Boolean active
) {
}
