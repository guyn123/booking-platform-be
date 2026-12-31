package com.example.booking.booking.repository;

import com.example.booking.booking.entity.Booking;
import com.example.booking.booking.entity.enums.BookingStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BookingRepository extends JpaRepository<Booking, UUID> {

    @Query("""
            SELECT b FROM Booking b
            WHERE b.venueId = :venueId
              AND b.tenantId = :tenantId
              AND b.startAt < :rangeEnd
              AND b.endAt > :rangeStart
              AND (
                    b.status IN :confirmedStatuses
                    OR (b.status = com.example.booking.booking.entity.enums.BookingStatus.HELD
                        AND b.holdExpiresAt > :now)
              )
            ORDER BY b.startAt ASC
            """)
    List<Booking> findOccupyingBookingsForVenue(
            @Param("venueId") UUID venueId,
            @Param("tenantId") UUID tenantId,
            @Param("rangeStart") Instant rangeStart,
            @Param("rangeEnd") Instant rangeEnd,
            @Param("confirmedStatuses") Collection<BookingStatus> confirmedStatuses,
            @Param("now") Instant now
    );

    @Query("""
            SELECT b FROM Booking b
            WHERE b.venueId IN :venueIds
              AND b.startAt < :rangeEnd
              AND b.endAt > :rangeStart
              AND (
                    b.status IN :confirmedStatuses
                    OR (b.status = com.example.booking.booking.entity.enums.BookingStatus.HELD
                        AND b.holdExpiresAt > :now)
              )
            ORDER BY b.startAt ASC
            """)
    List<Booking> findOccupyingBookingsForVenues(
            @Param("venueIds") Collection<UUID> venueIds,
            @Param("rangeStart") Instant rangeStart,
            @Param("rangeEnd") Instant rangeEnd,
            @Param("confirmedStatuses") Collection<BookingStatus> confirmedStatuses,
            @Param("now") Instant now
    );

    @Query("""
            SELECT b FROM Booking b
            WHERE b.resourceId = :resourceId
              AND b.status = com.example.booking.booking.entity.enums.BookingStatus.HELD
              AND b.holdExpiresAt <= :now
              AND b.startAt < :endAt
              AND b.endAt > :startAt
            """)
    List<Booking> findExpiredOverlappingHoldsForResource(
            @Param("resourceId") UUID resourceId,
            @Param("startAt") Instant startAt,
            @Param("endAt") Instant endAt,
            @Param("now") Instant now
    );

    @Query("""
            SELECT COUNT(b) > 0 FROM Booking b
            WHERE b.resourceId = :resourceId
              AND b.startAt < :endAt
              AND b.endAt > :startAt
              AND (
                    b.status IN :confirmedStatuses
                    OR (b.status = com.example.booking.booking.entity.enums.BookingStatus.HELD
                        AND b.holdExpiresAt > :now)
              )
            """)
    boolean existsOverlappingOccupyingBooking(
            @Param("resourceId") UUID resourceId,
            @Param("startAt") Instant startAt,
            @Param("endAt") Instant endAt,
            @Param("confirmedStatuses") Collection<BookingStatus> confirmedStatuses,
            @Param("now") Instant now
    );

    @Query("""
            SELECT b FROM Booking b
            WHERE b.status = com.example.booking.booking.entity.enums.BookingStatus.HELD
              AND b.holdExpiresAt <= :now
            ORDER BY b.holdExpiresAt ASC
            """)
    List<Booking> findExpiredHolds(@Param("now") Instant now);

    @Query("""
            SELECT b FROM Booking b
            WHERE b.venueId = :venueId
              AND b.customerUserId = :customerUserId
              AND b.startAt >= :weekStart
              AND b.startAt < :weekEnd
              AND (
                    b.status IN :confirmedStatuses
                    OR (b.status = com.example.booking.booking.entity.enums.BookingStatus.HELD
                        AND b.holdExpiresAt > :now)
              )
            """)
    List<Booking> findActiveBookingsInWeekByCustomerUser(
            @Param("venueId") UUID venueId,
            @Param("customerUserId") UUID customerUserId,
            @Param("weekStart") Instant weekStart,
            @Param("weekEnd") Instant weekEnd,
            @Param("confirmedStatuses") Collection<BookingStatus> confirmedStatuses,
            @Param("now") Instant now
    );

    @Query("""
            SELECT b FROM Booking b
            WHERE b.venueId = :venueId
              AND LOWER(b.guestEmail) = LOWER(:guestEmail)
              AND b.startAt >= :weekStart
              AND b.startAt < :weekEnd
              AND (
                    b.status IN :confirmedStatuses
                    OR (b.status = com.example.booking.booking.entity.enums.BookingStatus.HELD
                        AND b.holdExpiresAt > :now)
              )
            """)
    List<Booking> findActiveBookingsInWeekByGuestEmail(
            @Param("venueId") UUID venueId,
            @Param("guestEmail") String guestEmail,
            @Param("weekStart") Instant weekStart,
            @Param("weekEnd") Instant weekEnd,
            @Param("confirmedStatuses") Collection<BookingStatus> confirmedStatuses,
            @Param("now") Instant now
    );

    @Query("""
            SELECT b FROM Booking b
            WHERE b.venueId = :venueId
              AND b.guestPhone = :guestPhone
              AND b.startAt >= :weekStart
              AND b.startAt < :weekEnd
              AND (
                    b.status IN :confirmedStatuses
                    OR (b.status = com.example.booking.booking.entity.enums.BookingStatus.HELD
                        AND b.holdExpiresAt > :now)
              )
            """)
    List<Booking> findActiveBookingsInWeekByGuestPhone(
            @Param("venueId") UUID venueId,
            @Param("guestPhone") String guestPhone,
            @Param("weekStart") Instant weekStart,
            @Param("weekEnd") Instant weekEnd,
            @Param("confirmedStatuses") Collection<BookingStatus> confirmedStatuses,
            @Param("now") Instant now
    );

    boolean existsByCode(String code);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT b FROM Booking b WHERE b.id = :id")
    Optional<Booking> findByIdForUpdate(@Param("id") UUID id);

    Optional<Booking> findByManageTokenHash(String manageTokenHash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT b FROM Booking b WHERE b.manageTokenHash = :manageTokenHash")
    Optional<Booking> findByManageTokenHashForUpdate(@Param("manageTokenHash") String manageTokenHash);

    @Query("""
            SELECT b FROM Booking b
            WHERE b.venueId = :venueId
              AND b.tenantId = :tenantId
              AND b.startAt < :rangeEnd
              AND b.endAt > :rangeStart
              AND b.status <> com.example.booking.booking.entity.enums.BookingStatus.EXPIRED
              AND (
                    b.status <> com.example.booking.booking.entity.enums.BookingStatus.HELD
                    OR b.holdExpiresAt > :now
              )
            ORDER BY b.startAt ASC, b.createdAt ASC
            """)
    List<Booking> findDailyBookingsForVenue(
            @Param("venueId") UUID venueId,
            @Param("tenantId") UUID tenantId,
            @Param("rangeStart") Instant rangeStart,
            @Param("rangeEnd") Instant rangeEnd,
            @Param("now") Instant now
    );

    Optional<Booking> findByCodeIgnoreCaseAndTenantId(String code, UUID tenantId);

    Optional<Booking> findByIdAndTenantId(UUID id, UUID tenantId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT b FROM Booking b WHERE b.id = :id AND b.tenantId = :tenantId")
    Optional<Booking> findByIdAndTenantIdForUpdate(
            @Param("id") UUID id,
            @Param("tenantId") UUID tenantId
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT b FROM Booking b WHERE LOWER(b.code) = LOWER(:code) AND b.tenantId = :tenantId")
    Optional<Booking> findByCodeIgnoreCaseAndTenantIdForUpdate(
            @Param("code") String code,
            @Param("tenantId") UUID tenantId
    );

    List<Booking> findAllByCustomerUserIdOrderByStartAtDescCreatedAtDesc(UUID customerUserId);

    Optional<Booking> findByIdAndCustomerUserId(UUID id, UUID customerUserId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT b FROM Booking b WHERE b.id = :id AND b.customerUserId = :customerUserId")
    Optional<Booking> findByIdAndCustomerUserIdForUpdate(
            @Param("id") UUID id,
            @Param("customerUserId") UUID customerUserId
    );

    @Query("""
            SELECT b FROM Booking b
            WHERE b.tenantId = :tenantId
              AND b.venueId IN :venueIds
              AND b.startAt >= :rangeStart
              AND b.startAt < :rangeEnd
              AND b.status <> com.example.booking.booking.entity.enums.BookingStatus.EXPIRED
              AND b.status <> com.example.booking.booking.entity.enums.BookingStatus.HELD
            ORDER BY b.startAt ASC
            """)
    List<Booking> findReportBookingsForVenues(
            @Param("tenantId") UUID tenantId,
            @Param("venueIds") Collection<UUID> venueIds,
            @Param("rangeStart") Instant rangeStart,
            @Param("rangeEnd") Instant rangeEnd
    );
}
