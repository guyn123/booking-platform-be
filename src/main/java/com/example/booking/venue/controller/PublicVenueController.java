package com.example.booking.venue.controller;

import com.example.booking.common.api.ApiResponse;
import com.example.booking.pricing.dto.PriceCalculationResult;
import com.example.booking.venue.dto.PublicPriceQuoteRequest;
import com.example.booking.venue.dto.PublicVenueDetailResponse;
import com.example.booking.venue.dto.VenueAvailabilityResponse;
import com.example.booking.venue.service.PublicVenueService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/public/venues")
@RequiredArgsConstructor
public class PublicVenueController {

    private final PublicVenueService publicVenueService;

    @GetMapping("/{slug}")
    public ResponseEntity<ApiResponse<PublicVenueDetailResponse>> getPublicVenue(
            @PathVariable String slug
    ) {
        return ResponseEntity.ok(ApiResponse.ok(publicVenueService.getPublicVenueBySlug(slug)));
    }

    @GetMapping("/{slug}/availability")
    public ResponseEntity<ApiResponse<VenueAvailabilityResponse>> getVenueAvailability(
            @PathVariable String slug,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) UUID resourceTypeId,
            @RequestParam(required = false) UUID resourceId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                publicVenueService.getVenueAvailability(slug, date, resourceTypeId, resourceId)
        ));
    }

    @PostMapping("/{slug}/price-quote")
    public ResponseEntity<ApiResponse<PriceCalculationResult>> quotePrice(
            @PathVariable String slug,
            @Valid @RequestBody PublicPriceQuoteRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.ok(publicVenueService.quotePrice(slug, request)));
    }
}
