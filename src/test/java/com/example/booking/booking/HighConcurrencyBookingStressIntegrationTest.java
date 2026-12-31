package com.example.booking.booking;

import com.example.booking.audit.repository.AuditLogRepository;
import com.example.booking.auth.repository.AppUserRepository;
import com.example.booking.auth.repository.EmailOtpRepository;
import com.example.booking.auth.repository.RefreshTokenRepository;
import com.example.booking.booking.dto.CreateBookingHoldRequest;
import com.example.booking.booking.entity.Booking;
import com.example.booking.booking.entity.enums.BookingStatus;
import com.example.booking.booking.repository.BookingEventRepository;
import com.example.booking.booking.repository.BookingRepository;
import com.example.booking.booking.service.BookingHoldService;
import com.example.booking.common.exception.AppException;
import com.example.booking.common.exception.ErrorCode;
import com.example.booking.notification.repository.EmailOutboxRepository;
import com.example.booking.policy.entity.BookingPolicy;
import com.example.booking.policy.repository.BookingPolicyRepository;
import com.example.booking.pricing.entity.PricingRule;
import com.example.booking.pricing.repository.PricingRuleRepository;
import com.example.booking.resource.entity.Resource;
import com.example.booking.resource.entity.ResourceType;
import com.example.booking.resource.entity.enums.ResourceCategory;
import com.example.booking.resource.repository.ResourceRepository;
import com.example.booking.resource.repository.ResourceTypeRepository;
import com.example.booking.tenant.entity.Plan;
import com.example.booking.tenant.entity.Tenant;
import com.example.booking.tenant.entity.enums.TenantStatus;
import com.example.booking.tenant.repository.PlanRepository;
import com.example.booking.tenant.repository.TenantRepository;
import com.example.booking.venue.entity.Venue;
import com.example.booking.venue.entity.VenueOpeningHours;
import com.example.booking.venue.entity.enums.VenueStatus;
import com.example.booking.venue.repository.VenueOpeningHoursRepository;
import com.example.booking.venue.repository.VenueRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Kiểm thử tải đồng thời cao (12–20 luồng tranh chấp cùng thời điểm) cho cơ chế giữ chỗ
 * nhằm đảm bảo tuyệt đối không trùng lịch trên cùng sân và không khóa oan giữa các sân khác nhau.
 */
@SpringBootTest
@ActiveProfiles("test")
class HighConcurrencyBookingStressIntegrationTest {

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    @Autowired
    private BookingHoldService bookingHoldService;
    @Autowired
    private AuditLogRepository auditLogRepository;
    @Autowired
    private BookingEventRepository bookingEventRepository;
    @Autowired
    private BookingRepository bookingRepository;
    @Autowired
    private PricingRuleRepository pricingRuleRepository;
    @Autowired
    private BookingPolicyRepository bookingPolicyRepository;
    @Autowired
    private ResourceRepository resourceRepository;
    @Autowired
    private ResourceTypeRepository resourceTypeRepository;
    @Autowired
    private VenueOpeningHoursRepository venueOpeningHoursRepository;
    @Autowired
    private VenueRepository venueRepository;
    @Autowired
    private EmailOutboxRepository emailOutboxRepository;
    @Autowired
    private RefreshTokenRepository refreshTokenRepository;
    @Autowired
    private EmailOtpRepository emailOtpRepository;
    @Autowired
    private AppUserRepository appUserRepository;
    @Autowired
    private TenantRepository tenantRepository;
    @Autowired
    private PlanRepository planRepository;

    private LocalDate targetDate;
    private List<Resource> courts;

    @BeforeEach
    void setUp() {
        cleanAll();
        targetDate = LocalDate.now(VN_ZONE).plusDays(2);
        short targetDow = (short) targetDate.getDayOfWeek().getValue();

        planRepository.save(Plan.builder()
                .code("PRO")
                .name("Pro")
                .maxResources(50)
                .hasReports(true)
                .priceVndPerMonth(499_000L)
                .active(true)
                .build());

        Tenant tenant = tenantRepository.save(Tenant.builder()
                .name("Stress Arena")
                .status(TenantStatus.ACTIVE)
                .planCode("PRO")
                .build());

        Venue venue = venueRepository.save(Venue.builder()
                .tenantId(tenant.getId())
                .slug("stress-arena-hn")
                .name("Stress Arena Hà Nội")
                .address("99 Khuất Duy Tiến")
                .city("Hà Nội")
                .timezone("Asia/Ho_Chi_Minh")
                .status(VenueStatus.ACTIVE)
                .build());

        venueOpeningHoursRepository.save(VenueOpeningHours.builder()
                .tenantId(tenant.getId())
                .venueId(venue.getId())
                .dayOfWeek(targetDow)
                .openTime(LocalTime.of(6, 0))
                .closeTime(LocalTime.of(22, 0))
                .build());

        ResourceType type = resourceTypeRepository.save(ResourceType.builder()
                .code("STRESS_BADMINTON")
                .name("Cầu lông Stress")
                .category(ResourceCategory.THE_THAO)
                .slotMinutes((short) 60)
                .active(true)
                .build());

        bookingPolicyRepository.save(BookingPolicy.builder()
                .tenantId(tenant.getId())
                .venueId(venue.getId())
                .resourceTypeId(type.getId())
                .requireLogin(false)
                .holdMinutes((short) 10)
                .minDurationMinutes((short) 60)
                .maxDurationMinutes((short) 180)
                .minAdvanceMinutes(0)
                .maxAdvanceDays(30)
                .freeCancelHours(2)
                .depositPercent((short) 0)
                .build());

        pricingRuleRepository.save(PricingRule.builder()
                .tenantId(tenant.getId())
                .venueId(venue.getId())
                .resourceTypeId(type.getId())
                .name("Giá chuẩn")
                .daysOfWeek(List.of((short) 1, (short) 2, (short) 3, (short) 4, (short) 5, (short) 6, (short) 7))
                .startTime(LocalTime.of(6, 0))
                .endTime(LocalTime.of(22, 0))
                .pricePerHour(100_000L)
                .priority(10)
                .active(true)
                .build());

        courts = new ArrayList<>();
        for (int i = 1; i <= 4; i++) {
            courts.add(resourceRepository.save(Resource.builder()
                    .tenantId(tenant.getId())
                    .venueId(venue.getId())
                    .resourceTypeId(type.getId())
                    .name("Sân Stress 0" + i)
                    .capacity(4)
                    .active(true)
                    .sortOrder(i)
                    .build()));
        }
    }

    @AfterEach
    void tearDown() {
        cleanAll();
    }

    private void cleanAll() {
        auditLogRepository.deleteAll();
        bookingEventRepository.deleteAll();
        bookingRepository.deleteAll();
        pricingRuleRepository.deleteAll();
        bookingPolicyRepository.deleteAll();
        resourceRepository.deleteAll();
        resourceTypeRepository.deleteAll();
        venueOpeningHoursRepository.deleteAll();
        venueRepository.deleteAll();
        emailOutboxRepository.deleteAll();
        refreshTokenRepository.deleteAll();
        emailOtpRepository.deleteAll();
        appUserRepository.deleteAll();
        tenantRepository.deleteAll();
        planRepository.deleteAll();
    }

    @Test
    void twentyConcurrentThreads_sameCourtAndExactSameSlot_onlyOneWins() throws Exception {
        int threads = 20;
        UUID courtId = courts.get(0).getId();

        RaceOutcome outcome = runConcurrentHolds(threads, idx -> new CreateBookingHoldRequest(
                courtId, targetDate, LocalTime.of(18, 0), LocalTime.of(19, 0),
                "Khách " + idx, null, null, null, null, null
        ));

        assertThat(outcome.unexpectedErrors()).isEmpty();
        assertThat(outcome.successCount()).isEqualTo(1);
        assertThat(outcome.conflictCount()).isEqualTo(threads - 1);

        List<Booking> persisted = bookingRepository.findAll();
        assertThat(persisted).hasSize(1);
        assertThat(persisted.get(0).getStatus()).isEqualTo(BookingStatus.HELD);
    }

    @Test
    void sixteenConcurrentThreads_staggeredOverlappingIntervalsOnSameCourt_onlyOneWins() throws Exception {
        int threads = 16;
        UUID courtId = courts.get(0).getId();

        // Half request 17:00-19:00, half request 18:00-20:00 (overlap at 18:00-19:00)
        RaceOutcome outcome = runConcurrentHolds(threads, idx -> {
            LocalTime start = (idx % 2 == 0) ? LocalTime.of(17, 0) : LocalTime.of(18, 0);
            LocalTime end = (idx % 2 == 0) ? LocalTime.of(19, 0) : LocalTime.of(20, 0);
            return new CreateBookingHoldRequest(
                    courtId, targetDate, start, end,
                    "Khách overlap " + idx, null, null, null, null, null
            );
        });

        assertThat(outcome.unexpectedErrors()).isEmpty();
        assertThat(outcome.successCount()).isEqualTo(1);
        assertThat(outcome.conflictCount()).isEqualTo(threads - 1);
        assertThat(bookingRepository.findAll()).hasSize(1);
    }

    @Test
    void twelveConcurrentThreads_acrossFourDifferentCourts_exactlyOneWinsPerCourt() throws Exception {
        int threads = 12; // 4 courts * 3 racers each

        RaceOutcome outcome = runConcurrentHolds(threads, idx -> {
            UUID courtId = courts.get(idx % 4).getId();
            return new CreateBookingHoldRequest(
                    courtId, targetDate, LocalTime.of(19, 0), LocalTime.of(20, 0),
                    "Khách multi-court " + idx, null, null, null, null, null
            );
        });

        assertThat(outcome.unexpectedErrors()).isEmpty();
        assertThat(outcome.successCount()).isEqualTo(4);
        assertThat(outcome.conflictCount()).isEqualTo(8);
        assertThat(bookingRepository.findAll()).hasSize(4);
    }

    private record RaceOutcome(int successCount, int conflictCount, List<Throwable> unexpectedErrors) {
    }

    @FunctionalInterface
    private interface HoldRequestFactory {
        CreateBookingHoldRequest build(int index);
    }

    private RaceOutcome runConcurrentHolds(int threads, HoldRequestFactory factory) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch startGun = new CountDownLatch(1);
        AtomicInteger success = new AtomicInteger();
        AtomicInteger conflict = new AtomicInteger();
        List<Throwable> unexpected = new CopyOnWriteArrayList<>();
        List<Future<?>> futures = new ArrayList<>(threads);

        for (int i = 0; i < threads; i++) {
            final int idx = i;
            futures.add(pool.submit(() -> {
                ready.countDown();
                try {
                    startGun.await(10, TimeUnit.SECONDS);
                    bookingHoldService.createHold(factory.build(idx), null);
                    success.incrementAndGet();
                } catch (AppException ex) {
                    if (ex.getErrorCode() == ErrorCode.SLOT_ALREADY_TAKEN) {
                        conflict.incrementAndGet();
                    } else {
                        unexpected.add(ex);
                    }
                } catch (Throwable ex) {
                    unexpected.add(ex);
                }
            }));
        }

        assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
        startGun.countDown();
        for (Future<?> f : futures) {
            f.get(30, TimeUnit.SECONDS);
        }
        pool.shutdownNow();

        return new RaceOutcome(success.get(), conflict.get(), unexpected);
    }
}
