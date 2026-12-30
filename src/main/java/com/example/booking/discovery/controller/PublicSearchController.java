package com.example.booking.discovery.controller;

import com.example.booking.common.api.ApiResponse;
import com.example.booking.discovery.dto.PublicSearchFiltersResponse;
import com.example.booking.discovery.dto.PublicVenueSearchQuery;
import com.example.booking.discovery.dto.PublicVenueSearchResponse;
import com.example.booking.discovery.service.PublicSearchService;
import com.example.booking.resource.entity.enums.ResourceCategory;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Endpoint công khai phục vụ trang tìm kiếm đa cơ sở {@code /tim-san} và Landing Page {@code /}.
 */
@RestController
@RequestMapping("/api/v1/public/search")
@RequiredArgsConstructor
public class PublicSearchController {

    private static final String DYNAMIC_FILTER_PREFIX = "f_";

    private final PublicSearchService publicSearchService;

    @GetMapping("/filters")
    public ResponseEntity<ApiResponse<PublicSearchFiltersResponse>> getSearchFilters() {
        return ResponseEntity.ok(ApiResponse.ok(publicSearchService.getSearchFilters()));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<PublicVenueSearchResponse>> searchVenues(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String city,
            @RequestParam(required = false) String district,
            @RequestParam(required = false) ResourceCategory category,
            @RequestParam(required = false) String resourceTypeCode,
            @RequestParam(required = false) UUID resourceTypeId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.TIME) LocalTime startTime,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.TIME) LocalTime endTime,
            @RequestParam(defaultValue = "false") boolean onlyAvailable,
            @RequestParam(required = false) Integer minCapacity,
            @RequestParam(defaultValue = "featured") String sort,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "12") int size,
            @RequestParam MultiValueMap<String, String> allParams
    ) {
        Map<String, String> dynamicFilters = extractDynamicFilters(allParams);

        PublicVenueSearchQuery query = new PublicVenueSearchQuery(
                q,
                city,
                district,
                category,
                resourceTypeCode,
                resourceTypeId,
                date,
                startTime,
                endTime,
                onlyAvailable,
                minCapacity,
                dynamicFilters,
                sort,
                page,
                size
        );

        return ResponseEntity.ok(ApiResponse.ok(publicSearchService.searchVenues(query)));
    }

    private static Map<String, String> extractDynamicFilters(MultiValueMap<String, String> allParams) {
        if (allParams == null || allParams.isEmpty()) {
            return Map.of();
        }
        Map<String, String> dynamic = new LinkedHashMap<>();
        allParams.forEach((paramName, values) -> {
            if (paramName != null && paramName.startsWith(DYNAMIC_FILTER_PREFIX) && values != null && !values.isEmpty()) {
                String key = paramName.substring(DYNAMIC_FILTER_PREFIX.length()).trim();
                String firstNonBlank = values.stream()
                        .filter(v -> v != null && !v.isBlank())
                        .findFirst()
                        .orElse(null);
                if (!key.isEmpty() && firstNonBlank != null) {
                    dynamic.put(key, firstNonBlank.trim());
                }
            }
        });
        return dynamic;
    }
}
