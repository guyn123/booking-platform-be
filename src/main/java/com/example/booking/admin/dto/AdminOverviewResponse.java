package com.example.booking.admin.dto;

public record AdminOverviewResponse(
        long totalTenants,
        long activeTenants,
        long pendingTenants,
        long suspendedTenants,
        long totalVenues,
        long activeVenues,
        long totalActiveResources,
        long totalUsers,
        long totalOwners,
        long totalStaff,
        long totalCustomers,
        long totalBookings,
        long activePlans,
        long totalSystemResourceTypes,
        long recentAuditCount24h
) {
}
