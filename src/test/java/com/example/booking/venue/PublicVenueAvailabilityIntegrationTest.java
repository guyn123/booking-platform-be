package com.example.booking.venue;

import com.example.booking.auth.repository.AppUserRepository;
import com.example.booking.auth.repository.EmailOtpRepository;
import com.example.booking.auth.repository.RefreshTokenRepository;
import com.example.booking.booking.entity.Booking;
import com.example.booking.booking.entity.enums.BookingStatus;
import com.example.booking.booking.repository.BookingRepository;
import com.example.booking.policy.repository.BookingPolicyRepository;
import com.example.booking.pricing.repository.PricingRuleRepository;
import com.example.booking.resource.entity.ResourceType;
import com.example.booking.resource.entity.enums.ResourceCategory;
import com.example.booking.resource.repository.ResourceRepository;
import com.example.booking.resource.repository.ResourceTypeRepository;
import com.example.booking.tenant.repository.TenantRepository;
import com.example.booking.venue.entity.Venue;
import com.example.booking.venue.entity.enums.VenueStatus;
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
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PublicVenueAvailabilityIntegrationTest {

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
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
    void publicVenueDetailAvailabilityAndPriceQuote_endToEndWithoutAuthentication() throws Exception {
        String ownerToken = registerOnboardAndGetOwnerToken("public-owner@fitzone.vn", "Owner Public", "FitZone Public");
        LocalDate targetDate = LocalDate.now(VN_ZONE).plusDays(2);
        short targetDayOfWeek = (short) targetDate.getDayOfWeek().getValue();
        LocalDate closedDate = targetDate.plusDays(1); // next day intentionally not in opening hours

        String venueId = createVenueWithOpeningDay(ownerToken, "fitzone-public", "FitZone Công Khai", targetDayOfWeek);
        String activeCourtId = createResource(ownerToken, venueId, badmintonType.getId().toString(), "Sân 01", true);
        String inactiveCourtId = createResource(ownerToken, venueId, badmintonType.getId().toString(), "Sân Bảo Trì", false);

        // Configure 30% deposit policy
        mockMvc.perform(put("/api/v1/owner/venues/" + venueId + "/policies/" + badmintonType.getId())
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "requireLogin": false,
                                  "holdMinutes": 10,
                                  "minAdvanceMinutes": 0,
                                  "maxAdvanceDays": 30,
                                  "freeCancelHours": 2,
                                  "depositPercent": 30
                                }
                                """))
                .andExpect(status().isOk());

        // Off-peak 15:00-17:00 = 80k, Peak 17:00-21:00 = 120k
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
                                  "name": "Giờ vàng buổi tối",
                                  "daysOfWeek": [1,2,3,4,5,6,7],
                                  "startTime": "17:00",
                                  "endTime": "21:00",
                                  "pricePerHour": 120000,
                                  "priority": 10
                                }
                                """.formatted(badmintonType.getId())))
                .andExpect(status().isCreated());

        Venue venue = venueRepository.findById(UUID.fromString(venueId)).orElseThrow();
        UUID resourceUuid = UUID.fromString(activeCourtId);
        Instant now = Instant.now();

        // Insert real bookings: CONFIRMED 16-17, active HELD 17-18, expired HELD 18-19, CANCELLED 19-20
        bookingRepository.save(Booking.builder()
                .tenantId(venue.getTenantId())
                .venueId(venue.getId())
                .resourceId(resourceUuid)
                .code("BK-CONFIRMED")
                .status(BookingStatus.CONFIRMED)
                .startAt(ZonedDateTime.of(targetDate, LocalTime.of(16, 0), VN_ZONE).toInstant())
                .endAt(ZonedDateTime.of(targetDate, LocalTime.of(17, 0), VN_ZONE).toInstant())
                .confirmedAt(now)
                .build());

        bookingRepository.save(Booking.builder()
                .tenantId(venue.getTenantId())
                .venueId(venue.getId())
                .resourceId(resourceUuid)
                .code("BK-HELD-ACTIVE")
                .status(BookingStatus.HELD)
                .startAt(ZonedDateTime.of(targetDate, LocalTime.of(17, 0), VN_ZONE).toInstant())
                .endAt(ZonedDateTime.of(targetDate, LocalTime.of(18, 0), VN_ZONE).toInstant())
                .holdExpiresAt(now.plusSeconds(600))
                .build());

        bookingRepository.save(Booking.builder()
                .tenantId(venue.getTenantId())
                .venueId(venue.getId())
                .resourceId(resourceUuid)
                .code("BK-HELD-EXPIRED")
                .status(BookingStatus.HELD)
                .startAt(ZonedDateTime.of(targetDate, LocalTime.of(18, 0), VN_ZONE).toInstant())
                .endAt(ZonedDateTime.of(targetDate, LocalTime.of(19, 0), VN_ZONE).toInstant())
                .holdExpiresAt(now.minusSeconds(300))
                .build());

        bookingRepository.save(Booking.builder()
                .tenantId(venue.getTenantId())
                .venueId(venue.getId())
                .resourceId(resourceUuid)
                .code("BK-CANCELLED")
                .status(BookingStatus.CANCELLED)
                .startAt(ZonedDateTime.of(targetDate, LocalTime.of(19, 0), VN_ZONE).toInstant())
                .endAt(ZonedDateTime.of(targetDate, LocalTime.of(20, 0), VN_ZONE).toInstant())
                .cancelledAt(now)
                .build());

        // 1. Public Venue Detail (no auth header) — exposes only active resources & no sensitive fields
        mockMvc.perform(get("/api/v1/public/venues/fitzone-public"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.slug").value("fitzone-public"))
                .andExpect(jsonPath("$.data.tenantId").doesNotExist())
                .andExpect(jsonPath("$.data.bankAccountNo").doesNotExist())
                .andExpect(jsonPath("$.data.resources.length()").value(1))
                .andExpect(jsonPath("$.data.resources[0].name").value("Sân 01"))
                .andExpect(jsonPath("$.data.resourceTypes[0].policy.depositPercent").value(30))
                .andExpect(jsonPath("$.data.minPricePerHour").value(80000))
                .andExpect(jsonPath("$.data.maxPricePerHour").value(120000));

        // 2. Public Availability Grid (15:00-20:00 => 5 slots of 60m)
        mockMvc.perform(get("/api/v1/public/venues/fitzone-public/availability")
                        .param("date", targetDate.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.open").value(true))
                .andExpect(jsonPath("$.data.resources.length()").value(1))
                .andExpect(jsonPath("$.data.resources[0].slots.length()").value(5))
                // 15:00-16:00 AVAILABLE (80k, deposit 24k)
                .andExpect(jsonPath("$.data.resources[0].slots[0].status").value("AVAILABLE"))
                .andExpect(jsonPath("$.data.resources[0].slots[0].bookable").value(true))
                .andExpect(jsonPath("$.data.resources[0].slots[0].price").value(80000))
                .andExpect(jsonPath("$.data.resources[0].slots[0].depositRequired").value(24000))
                // 16:00-17:00 BOOKED (CONFIRMED)
                .andExpect(jsonPath("$.data.resources[0].slots[1].status").value("BOOKED"))
                .andExpect(jsonPath("$.data.resources[0].slots[1].bookable").value(false))
                // 17:00-18:00 HELD (unexpired)
                .andExpect(jsonPath("$.data.resources[0].slots[2].status").value("HELD"))
                .andExpect(jsonPath("$.data.resources[0].slots[2].bookable").value(false))
                .andExpect(jsonPath("$.data.resources[0].slots[2].price").value(120000))
                // 18:00-19:00 AVAILABLE (expired HELD ignored)
                .andExpect(jsonPath("$.data.resources[0].slots[3].status").value("AVAILABLE"))
                .andExpect(jsonPath("$.data.resources[0].slots[3].bookable").value(true))
                // 19:00-20:00 AVAILABLE (CANCELLED ignored)
                .andExpect(jsonPath("$.data.resources[0].slots[4].status").value("AVAILABLE"))
                .andExpect(jsonPath("$.data.resources[0].slots[4].bookable").value(true));

        // 3. Closed day returns open = false & empty slots
        mockMvc.perform(get("/api/v1/public/venues/fitzone-public/availability")
                        .param("date", closedDate.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.open").value(false))
                .andExpect(jsonPath("$.data.resources[0].slots.length()").value(0));

        // 4. Filtering by inactive resource returns 404 RESOURCE_NOT_FOUND
        mockMvc.perform(get("/api/v1/public/venues/fitzone-public/availability")
                        .param("date", targetDate.toString())
                        .param("resourceId", inactiveCourtId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));

        // 5. Malformed or missing date returns 400 VALIDATION_ERROR (never 500)
        mockMvc.perform(get("/api/v1/public/venues/fitzone-public/availability")
                        .param("date", "not-a-date"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mockMvc.perform(get("/api/v1/public/venues/fitzone-public/availability"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        // 6. Public Price Quote straddling 16:00-18:30 (80k + 180k = 260k, deposit 78k)
        mockMvc.perform(post("/api/v1/public/venues/fitzone-public/price-quote")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceId": "%s",
                                  "date": "%s",
                                  "startTime": "16:00",
                                  "endTime": "18:30"
                                }
                                """.formatted(activeCourtId, targetDate)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.priceTotal").value(260000))
                .andExpect(jsonPath("$.data.depositRequired").value(78000))
                .andExpect(jsonPath("$.data.priceBreakdown.length()").value(2));

        // 7. Hidden venue cannot be accessed publicly
        venue.setStatus(VenueStatus.HIDDEN);
        venueRepository.save(venue);

        mockMvc.perform(get("/api/v1/public/venues/fitzone-public"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("VENUE_NOT_FOUND"));
    }

    private String registerOnboardAndGetOwnerToken(String email, String fullName, String tenantName) throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "Password123", "fullName": "%s"}
                                """.formatted(email, fullName)))
                .andExpect(status().isCreated());

        MvcResult loginResult = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "Password123"}
                                """.formatted(email)))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode data = objectMapper.readTree(loginResult.getResponse().getContentAsString()).path("data");
        String accessToken = data.path("accessToken").asText();
        String refreshToken = data.path("refreshToken").asText();

        mockMvc.perform(post("/api/v1/owner/tenant")
                        .header("Authorization", "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + tenantName + "\"}"))
                .andExpect(status().isCreated());

        MvcResult refreshRes = mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + refreshToken + "\"}"))
                .andExpect(status().isOk())
                .andReturn();

        return objectMapper
                .readTree(refreshRes.getResponse().getContentAsString())
                .path("data").path("accessToken").asText();
    }

    private String createVenueWithOpeningDay(
            String ownerToken,
            String slug,
            String name,
            short openDayOfWeek
    ) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/owner/venues")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "slug": "%s",
                                  "name": "%s",
                                  "address": "123 Nguyễn Trãi",
                                  "city": "Hà Nội",
                                  "openingHours": [
                                    {"dayOfWeek": %d, "openTime": "15:00", "closeTime": "20:00"}
                                  ]
                                }
                                """.formatted(slug, name, openDayOfWeek)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).path("data").path("id").asText();
    }

    private String createResource(
            String ownerToken,
            String venueId,
            String typeId,
            String name,
            boolean active
    ) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/owner/venues/" + venueId + "/resources")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceTypeId": "%s",
                                  "name": "%s",
                                  "capacity": 4,
                                  "active": %s
                                }
                                """.formatted(typeId, name, active)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).path("data").path("id").asText();
    }
}
