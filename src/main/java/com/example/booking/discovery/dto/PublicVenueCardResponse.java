package com.example.booking.discovery.dto;

import com.example.booking.resource.entity.enums.ResourceCategory;

import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

/**
 * Thẻ cơ sở công khai dùng cho trang tìm kiếm /tim-san và Landing Page (không lộ dữ liệu nhạy cảm của tenant).
 */
public record PublicVenueCardResponse(
        UUID id,
        String slug,
        String name,
        String description,
        String address,
        String ward,
        String district,
        String city,
        String phone,
        String timezone,
        String coverImageUrl,
        String coverImageAlt,
        int imageCount,
        List<ResourceCategory> categories,
        List<String> resourceTypeCodes,
        List<String> resourceTypeNames,
        int activeResourceCount,
        int matchedResourceCount,
        Long minPricePerHour,
        Long maxPricePerHour,
        boolean openOnDate,
        LocalTime openTime,
        LocalTime closeTime,
        int availableSlotCount,
        List<String> quickSlots,
        List<String> highlightTags
) {
}
