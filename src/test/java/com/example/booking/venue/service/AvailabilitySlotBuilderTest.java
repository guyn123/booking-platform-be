package com.example.booking.venue.service;

import com.example.booking.booking.entity.Booking;
import com.example.booking.booking.entity.enums.BookingStatus;
import com.example.booking.policy.entity.BookingPolicy;
import com.example.booking.pricing.entity.PricingRule;
import com.example.booking.pricing.service.PricingCalculatorService;
import com.example.booking.resource.entity.Resource;
import com.example.booking.venue.dto.AvailabilitySlotResponse;
import com.example.booking.venue.dto.AvailabilitySlotStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.*;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AvailabilitySlotBuilderTest {

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private AvailabilitySlotBuilder slotBuilder;
    private UUID tenantId;
    private UUID venueId;
    private UUID badmintonTypeId;
    private Resource court1;

    @BeforeEach
    void setUp() {
        slotBuilder = new AvailabilitySlotBuilder(new PricingCalculatorService());
        tenantId = UUID.randomUUID();
        venueId = UUID.randomUUID();
        badmintonTypeId = UUID.randomUUID();
        court1 = Resource.builder()
                .id(UUID.randomUUID())
                .tenantId(tenantId)
                .venueId(venueId)
                .resourceTypeId(badmintonTypeId)
                .name("Sân 01")
                .active(true)
                .build();
    }

    @Test
    void buildSlots_openDayWithOffPeakAndPeakRules_generatesExactSlotGridWithPricesAndDeposits() {
        LocalDate date = LocalDate.of(2026, 6, 18);
        Instant now = ZonedDateTime.of(date, LocalTime.of(8, 0), VN_ZONE).toInstant();
        BookingPolicy policy = BookingPolicy.builder().depositPercent((short) 30).maxAdvanceDays(30).build();

        PricingRule offPeak = rule("Giờ thường", LocalTime.of(6, 0), LocalTime.of(17, 0), 80_000L);
        PricingRule peak = rule("Giờ vàng", LocalTime.of(17, 0), LocalTime.of(22, 0), 120_000L);

        List<AvailabilitySlotResponse> slots = slotBuilder.buildSlots(
                court1,
                (short) 60,
                date,
                LocalTime.of(16, 0),
                LocalTime.of(19, 0),
                VN_ZONE,
                now,
                List.of(),
                List.of(offPeak, peak),
                policy
        );

        assertThat(slots).hasSize(3);

        assertThat(slots.get(0).startTime()).isEqualTo(LocalTime.of(16, 0));
        assertThat(slots.get(0).endTime()).isEqualTo(LocalTime.of(17, 0));
        assertThat(slots.get(0).status()).isEqualTo(AvailabilitySlotStatus.AVAILABLE);
        assertThat(slots.get(0).bookable()).isTrue();
        assertThat(slots.get(0).price()).isEqualTo(80_000L);
        assertThat(slots.get(0).depositRequired()).isEqualTo(24_000L);
        assertThat(slots.get(0).pricingLabel()).isEqualTo("Giờ thường");

        assertThat(slots.get(1).startTime()).isEqualTo(LocalTime.of(17, 0));
        assertThat(slots.get(1).endTime()).isEqualTo(LocalTime.of(18, 0));
        assertThat(slots.get(1).price()).isEqualTo(120_000L);
        assertThat(slots.get(1).depositRequired()).isEqualTo(36_000L);
        assertThat(slots.get(1).pricingLabel()).isEqualTo("Giờ vàng");

        assertThat(slots.get(2).startTime()).isEqualTo(LocalTime.of(18, 0));
        assertThat(slots.get(2).endTime()).isEqualTo(LocalTime.of(19, 0));
        assertThat(slots.get(2).price()).isEqualTo(120_000L);
    }

    @Test
    void buildSlots_confirmedHeldAndExpiredHoldBookings_classifiesStatusesCorrectly() {
        LocalDate date = LocalDate.of(2026, 6, 18);
        Instant now = ZonedDateTime.of(date, LocalTime.of(7, 0), VN_ZONE).toInstant();
        PricingRule allDay = rule("Cả ngày", LocalTime.of(6, 0), LocalTime.of(22, 0), 100_000L);

        Booking confirmed = booking(date, LocalTime.of(8, 0), LocalTime.of(9, 0), BookingStatus.CONFIRMED, null);
        Booking activeHold = booking(date, LocalTime.of(9, 0), LocalTime.of(10, 0), BookingStatus.HELD, now.plusSeconds(300));
        Booking expiredHold = booking(date, LocalTime.of(10, 0), LocalTime.of(11, 0), BookingStatus.HELD, now.minusSeconds(60));
        Booking cancelled = booking(date, LocalTime.of(11, 0), LocalTime.of(12, 0), BookingStatus.CANCELLED, null);

        List<AvailabilitySlotResponse> slots = slotBuilder.buildSlots(
                court1,
                (short) 60,
                date,
                LocalTime.of(8, 0),
                LocalTime.of(12, 0),
                VN_ZONE,
                now,
                List.of(confirmed, activeHold, expiredHold, cancelled),
                List.of(allDay),
                null
        );

        assertThat(slots).hasSize(4);
        assertThat(slots.get(0).status()).isEqualTo(AvailabilitySlotStatus.BOOKED);
        assertThat(slots.get(0).bookable()).isFalse();

        assertThat(slots.get(1).status()).isEqualTo(AvailabilitySlotStatus.HELD);
        assertThat(slots.get(1).bookable()).isFalse();

        assertThat(slots.get(2).status()).isEqualTo(AvailabilitySlotStatus.AVAILABLE);
        assertThat(slots.get(2).bookable()).isTrue();

        assertThat(slots.get(3).status()).isEqualTo(AvailabilitySlotStatus.AVAILABLE);
        assertThat(slots.get(3).bookable()).isTrue();
    }

    @Test
    void buildSlots_pastAndMinAdvanceMinutesCutoff_marksPastNotBookable() {
        LocalDate date = LocalDate.of(2026, 6, 18);
        // 09:40 VN + 30m minAdvance => earliest bookable is 10:10
        Instant now = ZonedDateTime.of(date, LocalTime.of(9, 40), VN_ZONE).toInstant();
        BookingPolicy policy = BookingPolicy.builder().minAdvanceMinutes(30).maxAdvanceDays(30).build();
        PricingRule allDay = rule("Cả ngày", LocalTime.of(6, 0), LocalTime.of(22, 0), 100_000L);

        List<AvailabilitySlotResponse> slots = slotBuilder.buildSlots(
                court1,
                (short) 60,
                date,
                LocalTime.of(9, 0),
                LocalTime.of(12, 0),
                VN_ZONE,
                now,
                List.of(),
                List.of(allDay),
                policy
        );

        assertThat(slots).extracting(AvailabilitySlotResponse::status)
                .containsExactly(
                        AvailabilitySlotStatus.PAST,
                        AvailabilitySlotStatus.PAST,
                        AvailabilitySlotStatus.AVAILABLE
                );
        assertThat(slots).extracting(AvailabilitySlotResponse::bookable)
                .containsExactly(false, false, true);
    }

    @Test
    void buildSlots_dateBeyondMaxAdvanceDays_marksUnavailable() {
        LocalDate today = LocalDate.of(2026, 6, 18);
        LocalDate farDate = today.plusDays(8);
        Instant now = ZonedDateTime.of(today, LocalTime.of(9, 0), VN_ZONE).toInstant();
        BookingPolicy policy = BookingPolicy.builder().maxAdvanceDays(7).build();
        PricingRule allDay = rule("Cả ngày", LocalTime.of(6, 0), LocalTime.of(22, 0), 100_000L);

        List<AvailabilitySlotResponse> slots = slotBuilder.buildSlots(
                court1,
                (short) 60,
                farDate,
                LocalTime.of(8, 0),
                LocalTime.of(10, 0),
                VN_ZONE,
                now,
                List.of(),
                List.of(allDay),
                policy
        );

        assertThat(slots).hasSize(2);
        assertThat(slots).allSatisfy(slot -> {
            assertThat(slot.status()).isEqualTo(AvailabilitySlotStatus.UNAVAILABLE);
            assertThat(slot.bookable()).isFalse();
        });
    }

    @Test
    void buildSlots_uncoveredTimeWindow_marksUnpricedWithoutFailingOtherSlots() {
        LocalDate date = LocalDate.of(2026, 6, 18);
        Instant now = ZonedDateTime.of(date, LocalTime.of(5, 0), VN_ZONE).toInstant();
        PricingRule partialRule = rule("Sau 7h", LocalTime.of(7, 0), LocalTime.of(22, 0), 90_000L);

        List<AvailabilitySlotResponse> slots = slotBuilder.buildSlots(
                court1,
                (short) 60,
                date,
                LocalTime.of(6, 0),
                LocalTime.of(9, 0),
                VN_ZONE,
                now,
                List.of(),
                List.of(partialRule),
                null
        );

        assertThat(slots).hasSize(3);
        assertThat(slots.get(0).status()).isEqualTo(AvailabilitySlotStatus.UNPRICED);
        assertThat(slots.get(0).bookable()).isFalse();
        assertThat(slots.get(0).price()).isNull();

        assertThat(slots.get(1).status()).isEqualTo(AvailabilitySlotStatus.AVAILABLE);
        assertThat(slots.get(1).price()).isEqualTo(90_000L);
        assertThat(slots.get(2).status()).isEqualTo(AvailabilitySlotStatus.AVAILABLE);
    }

    @Test
    void buildSlots_lateNightCloseTimeNearMidnight_doesNotWrapAroundOrLoopInfinitely() {
        LocalDate date = LocalDate.of(2026, 6, 18);
        Instant now = ZonedDateTime.of(date, LocalTime.of(8, 0), VN_ZONE).toInstant();
        PricingRule evening = rule("Tối", LocalTime.of(18, 0), LocalTime.of(23, 59), 120_000L);

        List<AvailabilitySlotResponse> slots = slotBuilder.buildSlots(
                court1,
                (short) 60,
                date,
                LocalTime.of(21, 0),
                LocalTime.of(23, 30),
                VN_ZONE,
                now,
                List.of(),
                List.of(evening),
                null
        );

        assertThat(slots).hasSize(2);
        assertThat(slots.get(0).startTime()).isEqualTo(LocalTime.of(21, 0));
        assertThat(slots.get(0).endTime()).isEqualTo(LocalTime.of(22, 0));
        assertThat(slots.get(1).startTime()).isEqualTo(LocalTime.of(22, 0));
        assertThat(slots.get(1).endTime()).isEqualTo(LocalTime.of(23, 0));
    }

    @Test
    void buildSlots_slotStraddlingTwoPricingRules_computesExactSplitPrice() {
        LocalDate date = LocalDate.of(2026, 6, 18);
        Instant now = ZonedDateTime.of(date, LocalTime.of(8, 0), VN_ZONE).toInstant();
        PricingRule offPeak = rule("Giờ thường", LocalTime.of(6, 0), LocalTime.of(17, 0), 80_000L);
        PricingRule peak = rule("Giờ vàng", LocalTime.of(17, 0), LocalTime.of(22, 0), 120_000L);

        List<AvailabilitySlotResponse> slots = slotBuilder.buildSlots(
                court1,
                (short) 60,
                date,
                LocalTime.of(16, 30),
                LocalTime.of(18, 30),
                VN_ZONE,
                now,
                List.of(),
                List.of(offPeak, peak),
                null
        );

        assertThat(slots).hasSize(2);
        // 16:30-17:00 (40k) + 17:00-17:30 (60k) = 100,000 VND
        assertThat(slots.get(0).price()).isEqualTo(100_000L);
        assertThat(slots.get(0).pricingLabel()).isEqualTo("Nhiều khung giá");
        assertThat(slots.get(1).price()).isEqualTo(120_000L);
        assertThat(slots.get(1).pricingLabel()).isEqualTo("Giờ vàng");
    }

    private PricingRule rule(String name, LocalTime startTime, LocalTime endTime, long pricePerHour) {
        return PricingRule.builder()
                .id(UUID.randomUUID())
                .tenantId(tenantId)
                .venueId(venueId)
                .resourceTypeId(badmintonTypeId)
                .name(name)
                .daysOfWeek(PricingRule.ALL_DAYS)
                .startTime(startTime)
                .endTime(endTime)
                .pricePerHour(pricePerHour)
                .priority(0)
                .active(true)
                .build();
    }

    private Booking booking(
            LocalDate date,
            LocalTime startTime,
            LocalTime endTime,
            BookingStatus status,
            Instant holdExpiresAt
    ) {
        return Booking.builder()
                .id(UUID.randomUUID())
                .tenantId(tenantId)
                .venueId(venueId)
                .resourceId(court1.getId())
                .code("BK-" + UUID.randomUUID().toString().substring(0, 6))
                .status(status)
                .startAt(ZonedDateTime.of(date, startTime, VN_ZONE).toInstant())
                .endAt(ZonedDateTime.of(date, endTime, VN_ZONE).toInstant())
                .holdExpiresAt(holdExpiresAt)
                .build();
    }
}
