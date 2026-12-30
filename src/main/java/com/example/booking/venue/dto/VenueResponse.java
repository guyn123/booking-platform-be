package com.example.booking.venue.dto;

import com.example.booking.payment.util.VietnamBankCatalog;
import com.example.booking.venue.entity.Venue;
import com.example.booking.venue.entity.VenueOpeningHours;
import com.example.booking.venue.entity.enums.VenueStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record VenueResponse(
        UUID id,
        UUID tenantId,
        String slug,
        String name,
        String description,
        String address,
        String ward,
        String district,
        String city,
        BigDecimal latitude,
        BigDecimal longitude,
        String phone,
        String contactEmail,
        String timezone,
        VenueStatus status,
        String bankBin,
        String bankShortName,
        String bankAccountNo,
        String bankAccountName,
        boolean bankConfigured,
        long version,
        List<OpeningHoursResponse> openingHours,
        Instant createdAt,
        Instant updatedAt
) {
    public static VenueResponse from(Venue venue, List<VenueOpeningHours> hours) {
        List<OpeningHoursResponse> mappedHours = hours == null
                ? List.of()
                : hours.stream().map(OpeningHoursResponse::from).toList();
        return new VenueResponse(
                venue.getId(),
                venue.getTenantId(),
                venue.getSlug(),
                venue.getName(),
                venue.getDescription(),
                venue.getAddress(),
                venue.getWard(),
                venue.getDistrict(),
                venue.getCity(),
                venue.getLatitude(),
                venue.getLongitude(),
                venue.getPhone(),
                venue.getContactEmail(),
                venue.getTimezone(),
                venue.getStatus(),
                venue.getBankBin(),
                VietnamBankCatalog.resolveShortName(venue.getBankBin()),
                venue.getBankAccountNo(),
                venue.getBankAccountName(),
                VenueBankAccountResponse.isBankConfigured(venue),
                venue.getVersion(),
                mappedHours,
                venue.getCreatedAt(),
                venue.getUpdatedAt()
        );
    }
}
