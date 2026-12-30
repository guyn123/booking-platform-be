package com.example.booking.venue.dto;

import com.example.booking.payment.util.VietnamBankCatalog;
import com.example.booking.venue.entity.Venue;

import java.util.UUID;

public record VenueBankAccountResponse(
        UUID venueId,
        String bankBin,
        String bankShortName,
        String bankAccountNo,
        String bankAccountName,
        boolean configured,
        long version
) {
    public static VenueBankAccountResponse from(Venue venue) {
        boolean configured = isBankConfigured(venue);
        return new VenueBankAccountResponse(
                venue.getId(),
                venue.getBankBin(),
                VietnamBankCatalog.resolveShortName(venue.getBankBin()),
                venue.getBankAccountNo(),
                venue.getBankAccountName(),
                configured,
                venue.getVersion()
        );
    }

    public static boolean isBankConfigured(Venue venue) {
        return venue.getBankBin() != null && !venue.getBankBin().isBlank()
                && venue.getBankAccountNo() != null && !venue.getBankAccountNo().isBlank()
                && venue.getBankAccountName() != null && !venue.getBankAccountName().isBlank();
    }
}
