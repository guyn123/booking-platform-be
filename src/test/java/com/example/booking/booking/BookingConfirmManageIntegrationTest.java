package com.example.booking.booking;

import com.example.booking.auth.repository.AppUserRepository;
import com.example.booking.auth.repository.EmailOtpRepository;
import com.example.booking.auth.repository.RefreshTokenRepository;
import com.example.booking.booking.entity.BookingEvent;
import com.example.booking.booking.repository.BookingEventRepository;
import com.example.booking.booking.repository.BookingRepository;
import com.example.booking.notification.entity.EmailOutbox;
import com.example.booking.notification.repository.EmailOutboxRepository;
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

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class BookingConfirmManageIntegrationTest {

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private EmailOutboxRepository emailOutboxRepository;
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
        emailOutboxRepository.deleteAll();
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
    void holdConfirmManageCancelAndRelease_endToEnd() throws Exception {
        LocalDate targetDate = LocalDate.now(VN_ZONE).plusDays(2);
        short targetDayOfWeek = (short) targetDate.getDayOfWeek().getValue();
        String courtId = setupVenueAndCourt("confirm-owner@fitzone.vn", "fitzone-confirm-e2e", targetDayOfWeek);

        // 1. Hold slot 16:00-18:00
        MvcResult holdRes = mockMvc.perform(post("/api/v1/public/bookings/hold")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceId": "%s",
                                  "date": "%s",
                                  "startTime": "16:00",
                                  "endTime": "18:00"
                                }
                                """.formatted(courtId, targetDate)))
                .andExpect(status().isCreated())
                .andReturn();

        JsonNode holdData = objectMapper.readTree(holdRes.getResponse().getContentAsString()).path("data");
        String bookingId = holdData.path("id").asText();
        String bookingCode = holdData.path("code").asText();
        String holdToken = holdData.path("holdToken").asText();

        // 2. Wrong holdToken rejected with 403 INVALID_HOLD_TOKEN
        mockMvc.perform(post("/api/v1/public/bookings/" + bookingId + "/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "holdToken": "invalid-token",
                                  "guestName": "Nguyễn Hương",
                                  "guestPhone": "0912345678"
                                }
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("INVALID_HOLD_TOKEN"));

        // 3. Guest confirm without name/contact rejected with 400 VALIDATION_ERROR
        mockMvc.perform(post("/api/v1/public/bookings/" + bookingId + "/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "holdToken": "%s"
                                }
                                """.formatted(holdToken)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        // 4. Confirm with valid holdToken + contact -> CONFIRMED + manageToken + email_outbox
        MvcResult confirmRes = mockMvc.perform(post("/api/v1/public/bookings/" + bookingId + "/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "holdToken": "%s",
                                  "guestName": "Nguyễn Thị Hương",
                                  "guestPhone": "0912345678",
                                  "guestEmail": "huong@example.com",
                                  "participants": 4,
                                  "note": "Mang thêm cầu"
                                }
                                """.formatted(holdToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.manageToken").isNotEmpty())
                .andExpect(jsonPath("$.data.booking.code").value(bookingCode))
                .andExpect(jsonPath("$.data.booking.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.data.booking.canCancel").value(true))
                .andExpect(jsonPath("$.data.booking.freeCancelEligible").value(true))
                .andExpect(jsonPath("$.data.booking.holdTokenHash").doesNotExist())
                .andExpect(jsonPath("$.data.booking.manageTokenHash").doesNotExist())
                .andReturn();

        String manageToken = objectMapper.readTree(confirmRes.getResponse().getContentAsString())
                .path("data").path("manageToken").asText();

        // 5. Replaying confirm fails with 409 BOOKING_ALREADY_CONFIRMED
        mockMvc.perform(post("/api/v1/public/bookings/" + bookingId + "/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "holdToken": "%s",
                                  "guestName": "Nguyễn Thị Hương",
                                  "guestPhone": "0912345678"
                                }
                                """.formatted(holdToken)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BOOKING_ALREADY_CONFIRMED"));

        // 6. Availability grid reflects BOOKED for 16:00-17:00 & 17:00-18:00
        mockMvc.perform(get("/api/v1/public/venues/fitzone-confirm-e2e/availability")
                        .param("date", targetDate.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resources[0].slots[1].status").value("BOOKED"))
                .andExpect(jsonPath("$.data.resources[0].slots[2].status").value("BOOKED"));

        // 7. Self-service GET via manageToken returns ticket detail; unknown token returns 404
        mockMvc.perform(get("/api/v1/public/bookings/manage/" + manageToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.code").value(bookingCode))
                .andExpect(jsonPath("$.data.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.data.guestName").value("Nguyễn Thị Hương"))
                .andExpect(jsonPath("$.data.priceTotal").value(200000));

        mockMvc.perform(get("/api/v1/public/bookings/manage/not-a-real-token"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("BOOKING_NOT_FOUND"));

        // 8. Self-service CANCEL via manageToken transitions to CANCELLED and frees slots immediately
        mockMvc.perform(post("/api/v1/public/bookings/manage/" + manageToken + "/cancel")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reason": "Đổi lịch công tác"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"))
                .andExpect(jsonPath("$.data.cancelledBy").value("CUSTOMER"))
                .andExpect(jsonPath("$.data.cancelReason").value("Đổi lịch công tác"))
                .andExpect(jsonPath("$.data.canCancel").value(false));

        List<BookingEvent> events = bookingEventRepository
                .findAllByBookingIdOrderByCreatedAtAscIdAsc(UUID.fromString(bookingId));
        assertThat(events).extracting(BookingEvent::getEventType)
                .containsExactly("BOOKING_HELD", "BOOKING_CONFIRMED", "BOOKING_CANCELLED");

        List<EmailOutbox> bookingEmails = emailOutboxRepository.findAll().stream()
                .filter(e -> "huong@example.com".equals(e.getToEmail()))
                .toList();
        assertThat(bookingEmails).extracting(EmailOutbox::getTemplate)
                .containsExactlyInAnyOrder("BOOKING_CONFIRMED", "BOOKING_CANCELLED");

        // 9. Slot is AVAILABLE again -> new hold succeeds, then releaseHold frees it immediately
        MvcResult secondHoldRes = mockMvc.perform(post("/api/v1/public/bookings/hold")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceId": "%s",
                                  "date": "%s",
                                  "startTime": "16:00",
                                  "endTime": "18:00"
                                }
                                """.formatted(courtId, targetDate)))
                .andExpect(status().isCreated())
                .andReturn();

        JsonNode secondHoldData = objectMapper.readTree(secondHoldRes.getResponse().getContentAsString()).path("data");
        mockMvc.perform(post("/api/v1/public/bookings/" + secondHoldData.path("id").asText() + "/release")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"holdToken": "%s"}
                                """.formatted(secondHoldData.path("holdToken").asText())))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/public/venues/fitzone-confirm-e2e/availability")
                        .param("date", targetDate.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resources[0].slots[1].status").value("AVAILABLE"))
                .andExpect(jsonPath("$.data.resources[0].slots[2].status").value("AVAILABLE"));
    }

    private String setupVenueAndCourt(String email, String slug, short openDayOfWeek) throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "Password123", "fullName": "Owner Confirm"}
                                """.formatted(email)))
                .andExpect(status().isCreated());

        MvcResult loginRes = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "Password123"}
                                """.formatted(email)))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode loginData = objectMapper.readTree(loginRes.getResponse().getContentAsString()).path("data");
        mockMvc.perform(post("/api/v1/owner/tenant")
                        .header("Authorization", "Bearer " + loginData.path("accessToken").asText())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"FitZone Confirm Tenant\"}"))
                .andExpect(status().isCreated());

        MvcResult refreshRes = mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + loginData.path("refreshToken").asText() + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String ownerToken = objectMapper.readTree(refreshRes.getResponse().getContentAsString())
                .path("data").path("accessToken").asText();

        MvcResult venueRes = mockMvc.perform(post("/api/v1/owner/venues")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "slug": "%s",
                                  "name": "FitZone Confirm",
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
                                  "pricePerHour": 80000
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
                                  "pricePerHour": 120000
                                }
                                """.formatted(badmintonType.getId())))
                .andExpect(status().isCreated());

        return courtId;
    }
}
