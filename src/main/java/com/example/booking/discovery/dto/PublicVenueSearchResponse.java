package com.example.booking.discovery.dto;

import java.time.LocalDate;
import java.util.List;

public record PublicVenueSearchResponse(
        LocalDate date,
        List<PublicVenueCardResponse> items,
        int page,
        int size,
        long totalItems,
        int totalPages
) {
}
