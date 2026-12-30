package com.example.booking.discovery.dto;

import java.util.List;

public record PublicSearchCityFilterOption(
        String city,
        int venueCount,
        List<String> districts
) {
}
