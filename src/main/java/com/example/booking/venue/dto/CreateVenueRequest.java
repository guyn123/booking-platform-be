package com.example.booking.venue.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;

public record CreateVenueRequest(
        @NotBlank(message = "Đường dẫn (slug) không được để trống")
        @Size(min = 3, max = 60, message = "Đường dẫn (slug) phải từ 3 đến 60 ký tự")
        @Pattern(
                regexp = "^[a-z0-9]+(-[a-z0-9]+)*$",
                message = "Đường dẫn (slug) chỉ gồm chữ thường không dấu, số và dấu gạch ngang"
        )
        String slug,

        @NotBlank(message = "Tên cơ sở không được để trống")
        @Size(max = 150, message = "Tên cơ sở tối đa 150 ký tự")
        String name,

        @Size(max = 2000, message = "Mô tả tối đa 2000 ký tự")
        String description,

        @NotBlank(message = "Địa chỉ không được để trống")
        @Size(max = 255, message = "Địa chỉ tối đa 255 ký tự")
        String address,

        @Size(max = 100, message = "Phường/Xã tối đa 100 ký tự")
        String ward,

        @Size(max = 100, message = "Quận/Huyện tối đa 100 ký tự")
        String district,

        @NotBlank(message = "Tỉnh/Thành phố không được để trống")
        @Size(max = 100, message = "Tỉnh/Thành phố tối đa 100 ký tự")
        String city,

        BigDecimal latitude,

        BigDecimal longitude,

        @Size(max = 20, message = "Số điện thoại tối đa 20 ký tự")
        String phone,

        @Email(message = "Email liên hệ không đúng định dạng")
        @Size(max = 150, message = "Email liên hệ tối đa 150 ký tự")
        String contactEmail,

        @Size(max = 64, message = "Múi giờ tối đa 64 ký tự")
        String timezone,

        List<@Valid OpeningHoursItemRequest> openingHours
) {
}
