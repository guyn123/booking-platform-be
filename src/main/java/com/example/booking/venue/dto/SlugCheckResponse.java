package com.example.booking.venue.dto;

public record SlugCheckResponse(
        String slug,
        boolean valid,
        boolean available
) {
}
