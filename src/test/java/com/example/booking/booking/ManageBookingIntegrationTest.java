package com.example.booking.booking;

import com.example.booking.auth.entity.AppUser;
import com.example.booking.auth.entity.enums.UserRole;
import com.example.booking.auth.entity.enums.UserStatus;
import com.example.booking.auth.repository.AppUserRepository;
import com.example.booking.auth.repository.EmailOtpRepository;
import com.example.booking.auth.repository.RefreshTokenRepository;
import com.example.booking.booking.entity.BookingEvent;
import com.example.booking.booking.entity.enums.BookingActorType;
import com.example.booking.booking.repository.BookingEventRepository;
import com.example.booking.booking.repository.BookingRepository;
import com.example.booking.notification.entity.EmailOutbox;
import com.example.booking.notification.repository.EmailOutboxRepository;
import com.example.booking.payment.repository.PaymentRepository;
import com.example.booking.policy.repository.BookingPolicyRepository;
import com.example.booking.pricing.repository.PricingRuleRepository;
import com.example.booking.resource.entity.ResourceType;
import com.example.booking.resource.entity.enums.ResourceCategory;
import com.example.booking.resource.repository.ResourceRepository;
import com.example.booking.resource.repository.ResourceTypeRepository;
import com.example.booking.security.JwtService;
import com.example.booking.security.UserPrincipal;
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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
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
class ManageBookingIntegrationTest {

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private JwtService jwtService;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private PaymentRepository paymentRepository;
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
        paymentRepository.deleteAll();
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
    void operationsFlow_scheduleStaffBookingCheckInCompleteCancel_endToEnd() throws Exception {
        LocalDate targetDate = LocalDate.now(VN_ZONE).plusDays(2);
        short targetDayOfWeek = (short) targetDate.getDayOfWeek().getValue();
        TenantVenueFixture fixture = setupTenantVenueAndCourt(
                "ops-owner@fitzone.vn", "FitZone Ops Tenant", "fitzone-ops-e2e", targetDayOfWeek
        );

        // Create a STAFF user belonging to the same tenant
        AppUser staffUser = appUserRepository.save(AppUser.builder()
                .tenantId(fixture.tenantId())
                .email("ops-staff@fitzone.vn")
                .passwordHash(passwordEncoder.encode("Password123"))
                .fullName("Nhân Viên Quầy")
                .role(UserRole.STAFF)
                .status(UserStatus.ACTIVE)
                .emailVerifiedAt(Instant.now())
                .build());
        String staffToken = jwtService.generateAccessToken(new UserPrincipal(
                staffUser.getId(), staffUser.getTenantId(), staffUser.getEmail(), staffUser.getRole(), staffUser.getStatus()
        ));

        // 1. STAFF can list tenant venues on /api/v1/manage/venues, but cannot create venues on /api/v1/owner/venues
        mockMvc.perform(get("/api/v1/manage/venues")
                        .header("Authorization", "Bearer " + staffToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(fixture.venueId()));

        mockMvc.perform(post("/api/v1/owner/venues")
                        .header("Authorization", "Bearer " + staffToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"slug":"staff-blocked","name":"Blocked","address":"A","city":"HN"}
                                """))
                .andExpect(status().isForbidden());

        // 2. Public customer books 16:00-17:00 online (80,000 VND, 30% deposit = 24,000 VND)
        mockMvc.perform(put("/api/v1/owner/venues/" + fixture.venueId() + "/bank-account")
                        .header("Authorization", "Bearer " + fixture.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "bankBin": "970422",
                                  "bankAccountNo": "462005492005",
                                  "bankAccountName": "LE ANH QUAN"
                                }
                                """))
                .andExpect(status().isOk());

        MvcResult holdRes = mockMvc.perform(post("/api/v1/public/bookings/hold")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceId": "%s",
                                  "date": "%s",
                                  "startTime": "16:00",
                                  "endTime": "17:00"
                                }
                                """.formatted(fixture.courtId(), targetDate)))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode holdData = objectMapper.readTree(holdRes.getResponse().getContentAsString()).path("data");
        String onlineBookingId = holdData.path("id").asText();
        String onlineCode = holdData.path("code").asText();

        MvcResult payInitRes = mockMvc.perform(post("/api/v1/public/bookings/" + onlineBookingId + "/payments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "holdToken": "%s",
                                  "method": "VIETQR",
                                  "guestName": "Khách Online",
                                  "guestPhone": "0911222333",
                                  "guestEmail": "online@example.com"
                                }
                                """.formatted(holdData.path("holdToken").asText())))
                .andExpect(status().isCreated())
                .andReturn();
        String depositPaymentId = objectMapper.readTree(payInitRes.getResponse().getContentAsString())
                .path("data").path("id").asText();

        mockMvc.perform(post("/api/v1/manage/payments/" + depositPaymentId + "/confirm")
                        .header("Authorization", "Bearer " + staffToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.overview.bookingStatus").value("CONFIRMED"));

        // 3. STAFF creates counter booking 17:00-19:00 (240,000 VND)
        MvcResult staffCreateRes = mockMvc.perform(post("/api/v1/manage/venues/" + fixture.venueId() + "/bookings")
                        .header("Authorization", "Bearer " + staffToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceId": "%s",
                                  "date": "%s",
                                  "startTime": "17:00",
                                  "endTime": "19:00",
                                  "guestName": "Anh Tuấn Quầy",
                                  "guestPhone": "0903334444",
                                  "guestEmail": "tuan@example.com",
                                  "participants": 4,
                                  "note": "Đặt qua điện thoại"
                                }
                                """.formatted(fixture.courtId(), targetDate)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.data.source").value("STAFF"))
                .andExpect(jsonPath("$.data.priceTotal").value(240000))
                .andExpect(jsonPath("$.data.depositRequired").value(72000))
                .andReturn();
        String staffBookingId = objectMapper.readTree(staffCreateRes.getResponse().getContentAsString())
                .path("data").path("id").asText();

        // 4. Overlapping counter booking 18:00-19:00 is rejected with 409 SLOT_ALREADY_TAKEN
        mockMvc.perform(post("/api/v1/manage/venues/" + fixture.venueId() + "/bookings")
                        .header("Authorization", "Bearer " + staffToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceId": "%s",
                                  "date": "%s",
                                  "startTime": "18:00",
                                  "endTime": "19:00",
                                  "guestName": "Khách Trùng",
                                  "guestPhone": "0909998888"
                                }
                                """.formatted(fixture.courtId(), targetDate)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SLOT_ALREADY_TAKEN"));

        // 5. Counter booking with overridePriceTotal 150,000 VND for 19:00-20:00
        mockMvc.perform(post("/api/v1/manage/venues/" + fixture.venueId() + "/bookings")
                        .header("Authorization", "Bearer " + staffToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceId": "%s",
                                  "date": "%s",
                                  "startTime": "19:00",
                                  "endTime": "20:00",
                                  "guestName": "Khách Quen",
                                  "guestPhone": "0905556666",
                                  "overridePriceTotal": 150000
                                }
                                """.formatted(fixture.courtId(), targetDate)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.priceTotal").value(150000))
                .andExpect(jsonPath("$.data.depositRequired").value(45000));

        // 6. Lookup by code (case-insensitive) & Check-in by code
        mockMvc.perform(get("/api/v1/manage/bookings/lookup")
                        .header("Authorization", "Bearer " + staffToken)
                        .param("code", onlineCode.toLowerCase()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(onlineBookingId))
                .andExpect(jsonPath("$.data.customerName").value("Khách Online"));

        mockMvc.perform(post("/api/v1/manage/bookings/check-in-by-code")
                        .header("Authorization", "Bearer " + staffToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code": "%s"}
                                """.formatted(onlineCode.toLowerCase())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.checkedInAt").isNotEmpty());

        // Duplicate check-in fails with 409 BOOKING_ALREADY_CHECKED_IN
        mockMvc.perform(post("/api/v1/manage/bookings/" + onlineBookingId + "/check-in")
                        .header("Authorization", "Bearer " + staffToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BOOKING_ALREADY_CHECKED_IN"));

        // 7. Complete online booking
        mockMvc.perform(post("/api/v1/manage/bookings/" + onlineBookingId + "/complete")
                        .header("Authorization", "Bearer " + staffToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"));

        // 8. Cancel staff booking -> frees slot 17:00-19:00 and enqueues cancellation email
        mockMvc.perform(post("/api/v1/manage/bookings/" + staffBookingId + "/cancel")
                        .header("Authorization", "Bearer " + staffToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reason": "Khách gọi báo bận đột xuất"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"))
                .andExpect(jsonPath("$.data.cancelledBy").value("STAFF"))
                .andExpect(jsonPath("$.data.cancelReason").value("Khách gọi báo bận đột xuất"));

        // Verify slot 17:00-18:00 & 18:00-19:00 are AVAILABLE again on public availability
        mockMvc.perform(get("/api/v1/public/venues/fitzone-ops-e2e/availability")
                        .param("date", targetDate.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resources[0].slots[2].status").value("AVAILABLE"))
                .andExpect(jsonPath("$.data.resources[0].slots[3].status").value("AVAILABLE"));

        // 9. Daily schedule summary & includeCancelled toggle
        mockMvc.perform(get("/api/v1/manage/venues/" + fixture.venueId() + "/schedule")
                        .header("Authorization", "Bearer " + fixture.ownerToken())
                        .param("date", targetDate.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.open").value(true))
                .andExpect(jsonPath("$.data.stats.totalActiveBookings").value(2))
                .andExpect(jsonPath("$.data.stats.confirmedCount").value(1))
                .andExpect(jsonPath("$.data.stats.completedCount").value(1))
                .andExpect(jsonPath("$.data.stats.checkedInCount").value(1))
                .andExpect(jsonPath("$.data.stats.cancelledCount").value(1))
                .andExpect(jsonPath("$.data.stats.expectedRevenue").value(230000))
                .andExpect(jsonPath("$.data.resources[0].bookings.length()").value(2));

        mockMvc.perform(get("/api/v1/manage/venues/" + fixture.venueId() + "/schedule")
                        .header("Authorization", "Bearer " + fixture.ownerToken())
                        .param("date", targetDate.toString())
                        .param("includeCancelled", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resources[0].bookings.length()").value(3));

        // 10. Audit events and outbox emails recorded properly
        List<BookingEvent> onlineEvents = bookingEventRepository
                .findAllByBookingIdOrderByCreatedAtAscIdAsc(UUID.fromString(onlineBookingId));
        assertThat(onlineEvents).extracting(BookingEvent::getEventType)
                .containsExactly(
                        "BOOKING_HELD",
                        "PAYMENT_INITIALIZED",
                        "PAYMENT_CONFIRMED",
                        "BOOKING_CONFIRMED",
                        "BOOKING_CHECKED_IN",
                        "BOOKING_COMPLETED"
                );
        assertThat(onlineEvents.get(4).getActorType()).isEqualTo(BookingActorType.STAFF);
        assertThat(onlineEvents.get(4).getActorUserId()).isEqualTo(staffUser.getId());

        List<EmailOutbox> tuanEmails = emailOutboxRepository.findAll().stream()
                .filter(e -> "tuan@example.com".equals(e.getToEmail()))
                .toList();
        assertThat(tuanEmails).extracting(EmailOutbox::getTemplate)
                .containsExactlyInAnyOrder("BOOKING_CONFIRMED", "BOOKING_CANCELLED");
    }

    @Test
    void manageEndpoints_enforceRbacAndMultiTenantIsolation() throws Exception {
        LocalDate targetDate = LocalDate.now(VN_ZONE).plusDays(2);
        short targetDayOfWeek = (short) targetDate.getDayOfWeek().getValue();

        TenantVenueFixture tenantA = setupTenantVenueAndCourt(
                "owner-a@fitzone.vn", "Tenant A", "tenant-a-ops", targetDayOfWeek
        );
        TenantVenueFixture tenantB = setupTenantVenueAndCourt(
                "owner-b@fitzone.vn", "Tenant B", "tenant-b-ops", targetDayOfWeek
        );

        // Create a booking in Tenant A
        MvcResult createdRes = mockMvc.perform(post("/api/v1/manage/venues/" + tenantA.venueId() + "/bookings")
                        .header("Authorization", "Bearer " + tenantA.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceId": "%s",
                                  "date": "%s",
                                  "startTime": "16:00",
                                  "endTime": "17:00",
                                  "guestName": "Khách A",
                                  "guestPhone": "0901112222"
                                }
                                """.formatted(tenantA.courtId(), targetDate)))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode createdA = objectMapper.readTree(createdRes.getResponse().getContentAsString()).path("data");
        String bookingIdA = createdA.path("id").asText();
        String bookingCodeA = createdA.path("code").asText();

        // Register a CUSTOMER account
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"customer-ops@example.com","password":"Password123","fullName":"Khách Thường"}
                                """))
                .andExpect(status().isCreated());
        MvcResult customerLoginRes = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"customer-ops@example.com","password":"Password123"}
                                """))
                .andExpect(status().isOk())
                .andReturn();
        String customerToken = objectMapper.readTree(customerLoginRes.getResponse().getContentAsString())
                .path("data").path("accessToken").asText();

        // 1. Unauthenticated -> 401
        mockMvc.perform(get("/api/v1/manage/venues"))
                .andExpect(status().isUnauthorized());

        // 2. CUSTOMER -> 403 FORBIDDEN on all /api/v1/manage endpoints
        mockMvc.perform(get("/api/v1/manage/venues")
                        .header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/manage/venues/" + tenantA.venueId() + "/schedule")
                        .header("Authorization", "Bearer " + customerToken)
                        .param("date", targetDate.toString()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/manage/bookings/lookup")
                        .header("Authorization", "Bearer " + customerToken)
                        .param("code", bookingCodeA))
                .andExpect(status().isForbidden());

        // 3. Tenant B OWNER cannot view or mutate Tenant A's venue or booking (404 isolation)
        mockMvc.perform(get("/api/v1/manage/venues/" + tenantA.venueId() + "/schedule")
                        .header("Authorization", "Bearer " + tenantB.ownerToken())
                        .param("date", targetDate.toString()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("VENUE_NOT_FOUND"));

        mockMvc.perform(post("/api/v1/manage/venues/" + tenantA.venueId() + "/bookings")
                        .header("Authorization", "Bearer " + tenantB.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceId": "%s",
                                  "date": "%s",
                                  "startTime": "17:00",
                                  "endTime": "18:00",
                                  "guestName": "Cross Tenant",
                                  "guestPhone": "0900000000"
                                }
                                """.formatted(tenantA.courtId(), targetDate)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("VENUE_NOT_FOUND"));

        mockMvc.perform(get("/api/v1/manage/bookings/lookup")
                        .header("Authorization", "Bearer " + tenantB.ownerToken())
                        .param("code", bookingCodeA))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("BOOKING_NOT_FOUND"));

        mockMvc.perform(post("/api/v1/manage/bookings/check-in-by-code")
                        .header("Authorization", "Bearer " + tenantB.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code": "%s"}
                                """.formatted(bookingCodeA)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("BOOKING_NOT_FOUND"));

        mockMvc.perform(post("/api/v1/manage/bookings/" + bookingIdA + "/check-in")
                        .header("Authorization", "Bearer " + tenantB.ownerToken()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("BOOKING_NOT_FOUND"));

        mockMvc.perform(post("/api/v1/manage/bookings/" + bookingIdA + "/complete")
                        .header("Authorization", "Bearer " + tenantB.ownerToken()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("BOOKING_NOT_FOUND"));

        mockMvc.perform(post("/api/v1/manage/bookings/" + bookingIdA + "/cancel")
                        .header("Authorization", "Bearer " + tenantB.ownerToken()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("BOOKING_NOT_FOUND"));
    }

    private TenantVenueFixture setupTenantVenueAndCourt(
            String email,
            String tenantName,
            String slug,
            short openDayOfWeek
    ) throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "Password123", "fullName": "Owner Ops"}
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
        MvcResult tenantRes = mockMvc.perform(post("/api/v1/owner/tenant")
                        .header("Authorization", "Bearer " + loginData.path("accessToken").asText())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "%s"}
                                """.formatted(tenantName)))
                .andExpect(status().isCreated())
                .andReturn();
        UUID tenantId = UUID.fromString(objectMapper.readTree(tenantRes.getResponse().getContentAsString())
                .path("data").path("id").asText());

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
                                  "name": "%s Venue",
                                  "address": "123 Nguyễn Trãi",
                                  "city": "Hà Nội",
                                  "openingHours": [
                                    {"dayOfWeek": %d, "openTime": "15:00", "closeTime": "21:00"}
                                  ]
                                }
                                """.formatted(slug, tenantName, openDayOfWeek)))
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

        return new TenantVenueFixture(tenantId, ownerToken, venueId, courtId);
    }

    private record TenantVenueFixture(UUID tenantId, String ownerToken, String venueId, String courtId) {
    }
}
