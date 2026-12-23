package com.example.booking.booking.repository;

import com.example.booking.booking.entity.Booking;
import com.example.booking.booking.entity.enums.BookingStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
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
}
