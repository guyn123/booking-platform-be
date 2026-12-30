package com.example.booking.discovery.dto;

import java.util.List;

public record PublicDynamicFilterField(
        String key,
        String label,
        String type,
        String source,
        List<String> options
) {
}
