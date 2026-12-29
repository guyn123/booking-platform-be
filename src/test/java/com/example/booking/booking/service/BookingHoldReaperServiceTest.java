package com.example.booking.booking.service;

import com.example.booking.booking.entity.Booking;
import com.example.booking.booking.entity.BookingEvent;
import com.example.booking.booking.entity.enums.BookingActorType;
import com.example.booking.booking.entity.enums.BookingStatus;
import com.example.booking.booking.repository.BookingEventRepository;
import com.example.booking.booking.repository.BookingRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BookingHoldReaperServiceTest {

    @Mock
    private BookingRepository bookingRepository;
    @Mock
    private BookingEventRepository bookingEventRepository;

    private BookingHoldReaperService reaperService;
    private Instant fixedNow;

    @BeforeEach
    void setUp() {
        fixedNow = Instant.parse("2026-06-18T10:00:00Z");
        reaperService = new BookingHoldReaperService(
                bookingRepository,
                bookingEventRepository,
                Clock.fixed(fixedNow, ZoneOffset.UTC)
        );
    }

    @Test
    void expireStaleHolds_marksExpiredHeldBookingsAndWritesSystemEvents() {
        Booking stale1 = Booking.builder()
                .id(UUID.randomUUID())
                .tenantId(UUID.randomUUID())
                .venueId(UUID.randomUUID())
                .resourceId(UUID.randomUUID())
                .code("DC-EXP001")
                .status(BookingStatus.HELD)
                .holdExpiresAt(fixedNow.minusSeconds(120))
                .build();
        Booking stale2 = Booking.builder()
                .id(UUID.randomUUID())
                .tenantId(UUID.randomUUID())
                .venueId(UUID.randomUUID())
                .resourceId(UUID.randomUUID())
                .code("DC-EXP002")
                .status(BookingStatus.HELD)
                .holdExpiresAt(fixedNow)
                .build();

        when(bookingRepository.findExpiredHolds(fixedNow)).thenReturn(List.of(stale1, stale2));

        int expiredCount = reaperService.expireStaleHolds();

        assertThat(expiredCount).isEqualTo(2);
        assertThat(stale1.getStatus()).isEqualTo(BookingStatus.EXPIRED);
        assertThat(stale2.getStatus()).isEqualTo(BookingStatus.EXPIRED);
        verify(bookingRepository, times(2)).save(any(Booking.class));

        ArgumentCaptor<BookingEvent> eventCaptor = ArgumentCaptor.forClass(BookingEvent.class);
        verify(bookingEventRepository, times(2)).save(eventCaptor.capture());
        assertThat(eventCaptor.getAllValues()).allSatisfy(event -> {
            assertThat(event.getEventType()).isEqualTo("BOOKING_EXPIRED");
            assertThat(event.getFromStatus()).isEqualTo("HELD");
            assertThat(event.getToStatus()).isEqualTo("EXPIRED");
            assertThat(event.getActorType()).isEqualTo(BookingActorType.SYSTEM);
            assertThat(event.getActorUserId()).isNull();
        });
    }

    @Test
    void expireStaleHolds_noExpiredHolds_returnsZeroWithoutWrites() {
        when(bookingRepository.findExpiredHolds(fixedNow)).thenReturn(List.of());

        int expiredCount = reaperService.expireStaleHolds();

        assertThat(expiredCount).isZero();
        verify(bookingRepository, never()).save(any());
        verify(bookingEventRepository, never()).save(any());
    }
}
