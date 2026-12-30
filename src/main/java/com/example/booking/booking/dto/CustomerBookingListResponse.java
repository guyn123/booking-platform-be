package com.example.booking.booking.dto;

import java.util.List;

public record CustomerBookingListResponse(
        List<CustomerBookingItemResponse> items,
        CustomerBookingCounts counts,
        int page,
        int size,
        long totalItems,
        int totalPages
) {
}
