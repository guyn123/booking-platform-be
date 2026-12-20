package com.example.booking.venue.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import java.util.List;

public record UpdateOpeningHoursRequest(
        @NotNull(message = "Danh sách giờ mở cửa không được để trống")
        List<@Valid OpeningHoursItemRequest> hours
) {
}
