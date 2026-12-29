package com.example.booking.booking.service;

import com.example.booking.booking.entity.Booking;
import com.example.booking.booking.entity.BookingEvent;
import com.example.booking.booking.entity.enums.BookingActorType;
import com.example.booking.booking.entity.enums.BookingStatus;
import com.example.booking.booking.repository.BookingEventRepository;
import com.example.booking.booking.repository.BookingRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Scheduled Reaper Job định kỳ chuyển các đơn giữ chỗ tạm ({@code HELD}) đã quá {@code hold_expires_at}
 * sang trạng thái {@code EXPIRED} để giải phóng khoảng thời gian khỏi GiST index {@code booking_no_overlap}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BookingHoldReaperService {

    private final BookingRepository bookingRepository;
    private final BookingEventRepository bookingEventRepository;
    private final Clock clock;

    @Scheduled(fixedDelayString = "${app.booking.hold-reaper-interval-ms:30000}")
    @Transactional
    public int expireStaleHolds() {
        Instant now = Instant.now(clock);
        List<Booking> expiredHolds = bookingRepository.findExpiredHolds(now);
        if (expiredHolds.isEmpty()) {
            return 0;
        }

        int count = 0;
        for (Booking booking : expiredHolds) {
            if (booking.getStatus() != BookingStatus.HELD
                    || booking.getHoldExpiresAt() == null
                    || booking.getHoldExpiresAt().isAfter(now)) {
                continue;
            }

            booking.setStatus(BookingStatus.EXPIRED);
            bookingRepository.save(booking);

            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("holdExpiresAt", booking.getHoldExpiresAt().toString());
            detail.put("expiredAt", now.toString());

            bookingEventRepository.save(BookingEvent.builder()
                    .tenantId(booking.getTenantId())
                    .bookingId(booking.getId())
                    .eventType("BOOKING_EXPIRED")
                    .fromStatus(BookingStatus.HELD.name())
                    .toStatus(BookingStatus.EXPIRED.name())
                    .actorType(BookingActorType.SYSTEM)
                    .actorUserId(null)
                    .detail(detail)
                    .createdAt(now)
                    .build());

            count++;
        }

        if (count > 0) {
            log.info("Expired {} stale HELD booking(s) at {}", count, now);
        }
        return count;
    }
}
