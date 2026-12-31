package com.example.booking.admin.service;

import com.example.booking.admin.dto.AdminOverviewResponse;
import com.example.booking.audit.repository.AuditLogRepository;
import com.example.booking.auth.entity.enums.UserRole;
import com.example.booking.auth.repository.AppUserRepository;
import com.example.booking.booking.repository.BookingRepository;
import com.example.booking.resource.repository.ResourceRepository;
import com.example.booking.resource.repository.ResourceTypeRepository;
import com.example.booking.tenant.entity.enums.TenantStatus;
import com.example.booking.tenant.repository.PlanRepository;
import com.example.booking.tenant.repository.TenantRepository;
import com.example.booking.venue.entity.enums.VenueStatus;
import com.example.booking.venue.repository.VenueRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Thống kê tổng quan toàn nền tảng dành cho {@code SUPER_ADMIN}.
 */
@Service
@RequiredArgsConstructor
public class AdminOverviewService {

    private final TenantRepository tenantRepository;
    private final VenueRepository venueRepository;
    private final ResourceRepository resourceRepository;
    private final AppUserRepository appUserRepository;
    private final BookingRepository bookingRepository;
    private final PlanRepository planRepository;
    private final ResourceTypeRepository resourceTypeRepository;
    private final AuditLogRepository auditLogRepository;
    private final Clock clock;

    @Transactional(readOnly = true)
    public AdminOverviewResponse getOverview() {
        long activeTenants = tenantRepository.countByStatus(TenantStatus.ACTIVE);
        long pendingTenants = tenantRepository.countByStatus(TenantStatus.PENDING);
        long suspendedTenants = tenantRepository.countByStatus(TenantStatus.SUSPENDED);
        long totalTenants = activeTenants + pendingTenants + suspendedTenants;

        long totalVenues = venueRepository.count();
        long activeVenues = venueRepository.countByStatus(VenueStatus.ACTIVE);
        long totalActiveResources = resourceRepository.countByActiveTrue();

        long totalUsers = appUserRepository.count();
        long totalOwners = appUserRepository.countByRole(UserRole.OWNER);
        long totalStaff = appUserRepository.countByRole(UserRole.STAFF);
        long totalCustomers = appUserRepository.countByRole(UserRole.CUSTOMER);

        long totalBookings = bookingRepository.count();
        long activePlans = planRepository.countByActiveTrue();
        long totalSystemResourceTypes = resourceTypeRepository.countByTenantIdIsNull();
        long recentAuditCount24h = auditLogRepository.countByCreatedAtGreaterThanEqual(
                Instant.now(clock).minus(Duration.ofHours(24))
        );

        return new AdminOverviewResponse(
                totalTenants,
                activeTenants,
                pendingTenants,
                suspendedTenants,
                totalVenues,
                activeVenues,
                totalActiveResources,
                totalUsers,
                totalOwners,
                totalStaff,
                totalCustomers,
                totalBookings,
                activePlans,
                totalSystemResourceTypes,
                recentAuditCount24h
        );
    }
}
