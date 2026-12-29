package com.example.booking.booking;

import com.example.booking.auth.repository.AppUserRepository;
import com.example.booking.auth.repository.EmailOtpRepository;
import com.example.booking.auth.repository.RefreshTokenRepository;
import com.example.booking.booking.dto.CreateBookingHoldRequest;
import com.example.booking.booking.entity.Booking;
import com.example.booking.booking.entity.BookingEvent;
import com.example.booking.booking.entity.enums.BookingActorType;
import com.example.booking.booking.entity.enums.BookingStatus;
import com.example.booking.booking.repository.BookingEventRepository;
import com.example.booking.booking.repository.BookingRepository;
import com.example.booking.booking.service.BookingHoldReaperService;
import com.example.booking.booking.service.BookingHoldService;
import com.example.booking.common.exception.AppException;
import com.example.booking.common.exception.ErrorCode;
import com.example.booking.policy.repository.BookingPolicyRepository;
import com.example.booking.pricing.repository.PricingRuleRepository;
import com.example.booking.resource.entity.ResourceType;
import com.example.booking.resource.entity.enums.ResourceCategory;
import com.example.booking.resource.repository.ResourceRepository;
import com.example.booking.resource.repository.ResourceTypeRepository;
import com.example.booking.tenant.repository.TenantRepository;
import com.example.booking.venue.repository.VenueOpeningHoursRepository;
import com.example.booking.venue.repository.VenueRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.*;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class BookingHoldIntegrationTest {

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private BookingHoldService bookingHoldService;
    @Autowired
    private BookingHoldReaperService bookingHoldReaperService;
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
    private RefreshTokenRepository refreshTokenRepository;
    @Autowired
    private EmailOtpRepository emailOtpRepository;
    @Autowired
    private AppUserRepository appUserRepository;
    @Autowired
    private TenantRepository tenantRepository;

    private ResourceType badmintonType;

    @BeforeEach
    void setUp() {
        cleanAll();
        badmintonType = resourceTypeRepository.save(ResourceType.builder()
                .tenantId(null)
                .code("BADMINTON")
                .name("Cầu lông")
                .category(ResourceCategory.THE_THAO)
                .slotMinutes((short) 60)
                .active(true)
                .build());
    }

    @AfterEach
    void tearDown() {
        cleanAll();
    }

    private void cleanAll() {
        bookingEventRepository.deleteAll();
        bookingRepository.deleteAll();
        pricingRuleRepository.deleteAll();
        bookingPolicyRepository.deleteAll();
        resourceRepository.deleteAll();
        resourceTypeRepository.deleteAll();
        venueOpeningHoursRepository.deleteAll();
        venueRepository.deleteAll();
        refreshTokenRepository.deleteAll();
        emailOtpRepository.deleteAll();
        appUserRepository.deleteAll();
        tenantRepository.deleteAll();
    }

    @Test
    void holdFlowAvailabilitySyncPolicyAndReaper_endToEnd() throws Exception {
        LocalDate targetDate = LocalDate.now(VN_ZONE).plusDays(2);
        short targetDayOfWeek = (short) targetDate.getDayOfWeek().getValue();
        SetupData setup = setupVenueWithCourtPricingAndPolicy(
                "hold-owner@fitzone.vn", "fitzone-hold-e2e", targetDayOfWeek
        );

        // 1. Guest creates a 2-hour hold straddling off-peak (80k) + peak (120k) -> 200k, deposit 60k (30%)
        MvcResult holdResult = mockMvc.perform(post("/api/v1/public/bookings/hold")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceId": "%s",
                                  "date": "%s",
                                  "startTime": "16:00",
                                  "endTime": "18:00",
                                  "guestName": "Khách Giữ Chỗ",
                                  "guestPhone": "0909123456",
                                  "guestEmail": "guest-hold@example.com",
                                  "participants": 4
                                }
                                """.formatted(setup.courtId(), targetDate)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("HELD"))
                .andExpect(jsonPath("$.data.priceTotal").value(200000))
                .andExpect(jsonPath("$.data.depositRequired").value(60000))
                .andExpect(jsonPath("$.data.holdMinutes").value(10))
                .andExpect(jsonPath("$.data.holdToken").isNotEmpty())
                .andExpect(jsonPath("$.data.priceBreakdown.length()").value(2))
                .andReturn();

        UUID firstBookingId = UUID.fromString(
                objectMapper.readTree(holdResult.getResponse().getContentAsString())
                        .path("data").path("id").asText()
        );

        // 2. Availability grid immediately reflects 16:00-17:00 & 17:00-18:00 as HELD, 18:00-19:00 AVAILABLE
        mockMvc.perform(get("/api/v1/public/venues/fitzone-hold-e2e/availability")
                        .param("date", targetDate.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resources[0].slots[1].status").value("HELD"))
                .andExpect(jsonPath("$.data.resources[0].slots[2].status").value("HELD"))
                .andExpect(jsonPath("$.data.resources[0].slots[3].status").value("AVAILABLE"));

        // 3. Overlapping hold attempt (17:00-19:00) is rejected with 409 SLOT_ALREADY_TAKEN
        mockMvc.perform(post("/api/v1/public/bookings/hold")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceId": "%s",
                                  "date": "%s",
                                  "startTime": "17:00",
                                  "endTime": "19:00"
                                }
                                """.formatted(setup.courtId(), targetDate)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SLOT_ALREADY_TAKEN"));

        // 4. Adjacent non-overlapping hold (18:00-19:00) succeeds (half-open [start, end) boundary)
        mockMvc.perform(post("/api/v1/public/bookings/hold")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceId": "%s",
                                  "date": "%s",
                                  "startTime": "18:00",
                                  "endTime": "19:00"
                                }
                                """.formatted(setup.courtId(), targetDate)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.priceTotal").value(120000));

        // 5. Duration exceeding maxDurationMinutes (180m) returns 400 BOOKING_POLICY_VIOLATION
        mockMvc.perform(post("/api/v1/public/bookings/hold")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceId": "%s",
                                  "date": "%s",
                                  "startTime": "15:00",
                                  "endTime": "19:00"
                                }
                                """.formatted(setup.courtId(), targetDate)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BOOKING_POLICY_VIOLATION"));

        // 6. Simulate hold expiry & run scheduled reaper -> transitions to EXPIRED & releases slots
        Booking firstBooking = bookingRepository.findById(firstBookingId).orElseThrow();
        firstBooking.setHoldExpiresAt(Instant.now().minusSeconds(120));
        bookingRepository.saveAndFlush(firstBooking);

        int expiredCount = bookingHoldReaperService.expireStaleHolds();
        assertThat(expiredCount).isEqualTo(1);

        Booking reaped = bookingRepository.findById(firstBookingId).orElseThrow();
        assertThat(reaped.getStatus()).isEqualTo(BookingStatus.EXPIRED);

        List<BookingEvent> events = bookingEventRepository.findAllByBookingIdOrderByCreatedAtAscIdAsc(firstBookingId);
        assertThat(events).hasSize(2);
        assertThat(events.get(0).getEventType()).isEqualTo("BOOKING_HELD");
        assertThat(events.get(1).getEventType()).isEqualTo("BOOKING_EXPIRED");
        assertThat(events.get(1).getActorType()).isEqualTo(BookingActorType.SYSTEM);

        // 7. After expiry, 16:00-18:00 can be held again cleanly
        mockMvc.perform(post("/api/v1/public/bookings/hold")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceId": "%s",
                                  "date": "%s",
                                  "startTime": "16:00",
                                  "endTime": "18:00"
                                }
                                """.formatted(setup.courtId(), targetDate)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("HELD"));
    }

    @Test
    void concurrentHoldsOnSameSlot_onlyOneSucceedsAndOthersReceive409() throws Exception {
        LocalDate targetDate = LocalDate.now(VN_ZONE).plusDays(3);
        short targetDayOfWeek = (short) targetDate.getDayOfWeek().getValue();
        SetupData setup = setupVenueWithCourtPricingAndPolicy(
                "race-owner@fitzone.vn", "fitzone-race-test", targetDayOfWeek
        );

        int threads = 4;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch startGun = new CountDownLatch(1);
        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger conflictCount = new AtomicInteger(0);
        List<Throwable> unexpectedErrors = new CopyOnWriteArrayList<>();

        List<Future<?>> futures = new ArrayList<>();
        UUID courtUuid = UUID.fromString(setup.courtId());

        for (int i = 0; i < threads; i++) {
            final int idx = i;
            futures.add(pool.submit(() -> {
                ready.countDown();
                try {
                    startGun.await(5, TimeUnit.SECONDS);
                    CreateBookingHoldRequest req = new CreateBookingHoldRequest(
                            courtUuid, targetDate, LocalTime.of(19, 0), LocalTime.of(20, 0),
                            "Người chơi " + idx, null, null, null, null, null
                    );
                    bookingHoldService.createHold(req, null);
                    successCount.incrementAndGet();
                } catch (AppException ex) {
                    if (ex.getErrorCode() == ErrorCode.SLOT_ALREADY_TAKEN) {
                        conflictCount.incrementAndGet();
                    } else {
                        unexpectedErrors.add(ex);
                    }
                } catch (Throwable ex) {
                    unexpectedErrors.add(ex);
                }
            }));
        }

        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        startGun.countDown();
        for (Future<?> f : futures) {
            f.get(15, TimeUnit.SECONDS);
        }
        pool.shutdownNow();

        assertThat(unexpectedErrors).isEmpty();
        assertThat(successCount.get()).isEqualTo(1);
        assertThat(conflictCount.get()).isEqualTo(threads - 1);

        List<Booking> persisted = bookingRepository.findAll();
        assertThat(persisted).hasSize(1);
        assertThat(persisted.get(0).getStatus()).isEqualTo(BookingStatus.HELD);
    }

    private record SetupData(String venueId, String courtId) {
    }

    private SetupData setupVenueWithCourtPricingAndPolicy(
            String email,
            String slug,
            short openDayOfWeek
    ) throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "Password123", "fullName": "Owner Hold"}
                                """.formatted(email)))
                .andExpect(status().isCreated());

        MvcResult loginResult = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "Password123"}
                                """.formatted(email)))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode loginData = objectMapper.readTree(loginResult.getResponse().getContentAsString()).path("data");
        String accessToken = loginData.path("accessToken").asText();
        String refreshToken = loginData.path("refreshToken").asText();

        mockMvc.perform(post("/api/v1/owner/tenant")
                        .header("Authorization", "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"FitZone Hold Tenant\"}"))
                .andExpect(status().isCreated());

        MvcResult refreshRes = mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + refreshToken + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String ownerToken = objectMapper
                .readTree(refreshRes.getResponse().getContentAsString())
                .path("data").path("accessToken").asText();

        MvcResult venueRes = mockMvc.perform(post("/api/v1/owner/venues")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "slug": "%s",
                                  "name": "FitZone Hold",
                                  "address": "123 Nguyễn Trãi",
                                  "city": "Hà Nội",
                                  "openingHours": [
                                    {"dayOfWeek": %d, "openTime": "15:00", "closeTime": "21:00"}
                                  ]
                                }
                                """.formatted(slug, openDayOfWeek)))
                .andExpect(status().isCreated())
                .andReturn();
        String venueId = objectMapper.readTree(venueRes.getResponse().getContentAsString())
                .path("data").path("id").asText();

        MvcResult courtRes = mockMvc.perform(post("/api/v1/owner/venues/" + venueId + "/resources")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"resourceTypeId": "%s", "name": "Sân 01", "capacity": 4}
                                """.formatted(badmintonType.getId())))
                .andExpect(status().isCreated())
                .andReturn();
        String courtId = objectMapper.readTree(courtRes.getResponse().getContentAsString())
                .path("data").path("id").asText();

        mockMvc.perform(put("/api/v1/owner/venues/" + venueId + "/policies/" + badmintonType.getId())
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "requireLogin": false,
                                  "holdMinutes": 10,
                                  "minDurationMinutes": 60,
                                  "maxDurationMinutes": 180,
                                  "minAdvanceMinutes": 0,
                                  "maxAdvanceDays": 30,
                                  "freeCancelHours": 2,
                                  "depositPercent": 30
                                }
                                """))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/owner/venues/" + venueId + "/pricing-rules")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceTypeId": "%s",
                                  "name": "Giờ thường",
                                  "daysOfWeek": [1,2,3,4,5,6,7],
                                  "startTime": "15:00",
                                  "endTime": "17:00",
                                  "pricePerHour": 80000,
                                  "priority": 0
                                }
                                """.formatted(badmintonType.getId())))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/owner/venues/" + venueId + "/pricing-rules")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceTypeId": "%s",
                                  "name": "Giờ vàng",
                                  "daysOfWeek": [1,2,3,4,5,6,7],
                                  "startTime": "17:00",
                                  "endTime": "21:00",
                                  "pricePerHour": 120000,
                                  "priority": 10
                                }
                                """.formatted(badmintonType.getId())))
                .andExpect(status().isCreated());

        return new SetupData(venueId, courtId);
    }
}
