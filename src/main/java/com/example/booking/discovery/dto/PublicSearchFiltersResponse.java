package com.example.booking.discovery.dto;

import java.util.List;

public record PublicSearchFiltersResponse(
        List<PublicSearchCityFilterOption> cities,
        List<PublicSearchCategoryOption> categories,
        List<PublicSearchResourceTypeOption> resourceTypes
) {
}
