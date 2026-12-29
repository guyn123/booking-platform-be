package com.example.booking.booking.repository;

import com.example.booking.booking.entity.BookingEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface BookingEventRepository extends JpaRepository<BookingEvent, Long> {

    List<BookingEvent> findAllByBookingIdOrderByCreatedAtAscIdAsc(UUID bookingId);
}
