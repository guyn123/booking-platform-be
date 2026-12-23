package com.example.booking.pricing.service;

import com.example.booking.common.exception.AppException;
import com.example.booking.common.exception.ErrorCode;
import com.example.booking.policy.entity.BookingPolicy;
import com.example.booking.pricing.dto.PriceCalculationResult;
import com.example.booking.pricing.entity.PricingRule;
import com.example.booking.resource.entity.Resource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.*;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PricingCalculatorServiceTest {

    private PricingCalculatorService calculator;

    private UUID tenantId;
    private UUID venueId;
    private UUID badmintonTypeId;
    private UUID court1Id;
    private Resource court1;

    @BeforeEach
    void setUp() {
        calculator = new PricingCalculatorService();
        tenantId = UUID.randomUUID();
        venueId = UUID.randomUUID();
        badmintonTypeId = UUID.randomUUID();
        court1Id = UUID.randomUUID();
        court1 = Resource.builder()
                .id(court1Id)
                .tenantId(tenantId)
                .venueId(venueId)
                .resourceTypeId(badmintonTypeId)
                .name("Sân 01")
                .build();
    }

    @Test
    void calculate_bookingStraddlingOffPeakAndPeak_splitsAccuratelyToTheDongAndComputesDeposit() {
        PricingRule offPeak = rule("Giờ thường", badmintonTypeId, null,
                PricingRule.ALL_DAYS, LocalTime.of(6, 0), LocalTime.of(17, 0), 80_000L, 0, null, null);
        PricingRule peak = rule("Giờ vàng buổi tối", badmintonTypeId, null,
                PricingRule.ALL_DAYS, LocalTime.of(17, 0), LocalTime.of(22, 0), 120_000L, 0, null, null);

        BookingPolicy policy = BookingPolicy.builder().depositPercent((short) 30).build();

        // Thursday 2026-06-18, 16:00 -> 18:30 (1h @ 80k + 1.5h @ 120k = 260,000 VND; 30% deposit = 78,000 VND)
        PriceCalculationResult result = calculator.calculate(
                court1,
                LocalDate.of(2026, 6, 18),
                LocalTime.of(16, 0),
                LocalTime.of(18, 30),
                List.of(offPeak, peak),
                policy
        );

        assertThat(result.totalDurationMinutes()).isEqualTo(150L);
        assertThat(result.priceTotal()).isEqualTo(260_000L);
        assertThat(result.depositPercent()).isEqualTo((short) 30);
        assertThat(result.depositRequired()).isEqualTo(78_000L);
        assertThat(result.priceBreakdown()).hasSize(2);
        assertThat(result.priceBreakdown().get(0).ruleName()).isEqualTo("Giờ thường");
        assertThat(result.priceBreakdown().get(0).durationMinutes()).isEqualTo(60L);
        assertThat(result.priceBreakdown().get(0).amount()).isEqualTo(80_000L);
        assertThat(result.priceBreakdown().get(1).ruleName()).isEqualTo("Giờ vàng buổi tối");
        assertThat(result.priceBreakdown().get(1).durationMinutes()).isEqualTo(90L);
        assertThat(result.priceBreakdown().get(1).amount()).isEqualTo(180_000L);
    }

    @Test
    void calculate_overlappingPriorityRules_higherPriorityOverridesMiddleWindowAndSplitsIntoThreeSegments() {
        PricingRule baseDay = rule("Cả ngày", badmintonTypeId, null,
                PricingRule.ALL_DAYS, LocalTime.of(6, 0), LocalTime.of(22, 0), 80_000L, 0, null, null);
        PricingRule peakOverlay = rule("Cao điểm", badmintonTypeId, null,
                PricingRule.ALL_DAYS, LocalTime.of(17, 0), LocalTime.of(21, 0), 120_000L, 10, null, null);

        // 16:00-17:00 (80k) + 17:00-21:00 (480k) + 21:00-22:00 (80k) = 640,000
        PriceCalculationResult result = calculator.calculate(
                court1,
                LocalDate.of(2026, 6, 18),
                LocalTime.of(16, 0),
                LocalTime.of(22, 0),
                List.of(baseDay, peakOverlay),
                null
        );

        assertThat(result.priceTotal()).isEqualTo(640_000L);
        assertThat(result.depositRequired()).isEqualTo(0L);
        assertThat(result.priceBreakdown()).hasSize(3);
        assertThat(result.priceBreakdown().get(1).ruleName()).isEqualTo("Cao điểm");
        assertThat(result.priceBreakdown().get(1).amount()).isEqualTo(480_000L);
    }

    @Test
    void calculate_resourceSpecificRuleOverridesResourceTypeAndVenueFallback() {
        PricingRule venueDefault = rule("Mặc định cơ sở", null, null,
                PricingRule.ALL_DAYS, LocalTime.of(6, 0), LocalTime.of(22, 0), 70_000L, 50, null, null);
        PricingRule typeRule = rule("Giá cầu lông", badmintonTypeId, null,
                PricingRule.ALL_DAYS, LocalTime.of(6, 0), LocalTime.of(22, 0), 120_000L, 10, null, null);
        PricingRule vipCourtRule = rule("Giá Sân 01 VIP", null, court1Id,
                PricingRule.ALL_DAYS, LocalTime.of(18, 0), LocalTime.of(22, 0), 200_000L, 0, null, null);

        // 17:00-18:00 uses typeRule (120k), 18:00-19:00 uses vipCourtRule (200k) => 320,000
        PriceCalculationResult result = calculator.calculate(
                court1,
                LocalDate.of(2026, 6, 18),
                LocalTime.of(17, 0),
                LocalTime.of(19, 0),
                List.of(venueDefault, typeRule, vipCourtRule),
                null
        );

        assertThat(result.priceTotal()).isEqualTo(320_000L);
        assertThat(result.priceBreakdown()).hasSize(2);
        assertThat(result.priceBreakdown().get(0).ruleName()).isEqualTo("Giá cầu lông");
        assertThat(result.priceBreakdown().get(1).ruleName()).isEqualTo("Giá Sân 01 VIP");
    }

    @Test
    void calculate_weekendDayFilterAndValidDateWindow_picksOnlyApplicableRule() {
        PricingRule weekdayRule = rule("Ngày thường", badmintonTypeId, null,
                List.of((short) 1, (short) 2, (short) 3, (short) 4, (short) 5),
                LocalTime.of(6, 0), LocalTime.of(22, 0), 90_000L, 0, null, null);
        PricingRule weekendRule = rule("Cuối tuần", badmintonTypeId, null,
                List.of((short) 6, (short) 7),
                LocalTime.of(6, 0), LocalTime.of(22, 0), 150_000L, 0,
                LocalDate.of(2026, 6, 1), LocalDate.of(2026, 6, 30));
        PricingRule expiredPromo = rule("Khuyến mãi hết hạn", badmintonTypeId, null,
                PricingRule.ALL_DAYS, LocalTime.of(6, 0), LocalTime.of(22, 0), 50_000L, 100,
                LocalDate.of(2026, 5, 1), LocalDate.of(2026, 5, 31));

        // 2026-06-20 is Saturday (dayOfWeek = 6)
        PriceCalculationResult result = calculator.calculate(
                court1,
                LocalDate.of(2026, 6, 20),
                LocalTime.of(9, 0),
                LocalTime.of(11, 0),
                List.of(weekdayRule, weekendRule, expiredPromo),
                null
        );

        assertThat(result.priceTotal()).isEqualTo(300_000L);
        assertThat(result.priceBreakdown()).hasSize(1);
        assertThat(result.priceBreakdown().get(0).ruleName()).isEqualTo("Cuối tuần");
    }

    @Test
    void calculate_uncoveredGapInBookingWindow_throwsPricingRuleNotFound() {
        PricingRule morning = rule("Sáng", badmintonTypeId, null,
                PricingRule.ALL_DAYS, LocalTime.of(6, 0), LocalTime.of(12, 0), 80_000L, 0, null, null);
        PricingRule afternoon = rule("Chiều", badmintonTypeId, null,
                PricingRule.ALL_DAYS, LocalTime.of(13, 0), LocalTime.of(22, 0), 100_000L, 0, null, null);

        // 12:00-13:00 has no rule
        assertThatThrownBy(() -> calculator.calculate(
                court1,
                LocalDate.of(2026, 6, 18),
                LocalTime.of(11, 0),
                LocalTime.of(14, 0),
                List.of(morning, afternoon),
                null
        ))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo(ErrorCode.PRICING_RULE_NOT_FOUND);
    }

    @Test
    void calculate_instantWindowInVenueTimezone_appliesVietnamLocalTimeRules() {
        PricingRule peak = rule("Giờ vàng", badmintonTypeId, null,
                PricingRule.ALL_DAYS, LocalTime.of(17, 0), LocalTime.of(22, 0), 120_000L, 0, null, null);

        ZoneId vnZone = ZoneId.of("Asia/Ho_Chi_Minh");
        // 2026-06-18 10:00Z -> 17:00+07:00; 12:00Z -> 19:00+07:00
        Instant startAt = Instant.parse("2026-06-18T10:00:00Z");
        Instant endAt = Instant.parse("2026-06-18T12:00:00Z");

        PriceCalculationResult result = calculator.calculate(
                court1, startAt, endAt, vnZone, List.of(peak),
                BookingPolicy.builder().depositPercent((short) 25).build()
        );

        assertThat(result.priceTotal()).isEqualTo(240_000L);
        assertThat(result.depositRequired()).isEqualTo(60_000L);
    }

    private PricingRule rule(
            String name,
            UUID resourceTypeId,
            UUID resourceId,
            List<Short> daysOfWeek,
            LocalTime startTime,
            LocalTime endTime,
            long pricePerHour,
            int priority,
            LocalDate validFrom,
            LocalDate validTo
    ) {
        return PricingRule.builder()
                .id(UUID.randomUUID())
                .tenantId(tenantId)
                .venueId(venueId)
                .resourceTypeId(resourceTypeId)
                .resourceId(resourceId)
                .name(name)
                .daysOfWeek(daysOfWeek)
                .startTime(startTime)
                .endTime(endTime)
                .pricePerHour(pricePerHour)
                .priority(priority)
                .validFrom(validFrom)
                .validTo(validTo)
                .active(true)
                .build();
    }
}
