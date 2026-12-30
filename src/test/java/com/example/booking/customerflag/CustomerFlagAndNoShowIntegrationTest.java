package com.example.booking.customerflag;

import com.example.booking.auth.entity.AppUser;
import com.example.booking.auth.entity.enums.UserRole;
import com.example.booking.auth.entity.enums.UserStatus;
import com.example.booking.auth.repository.AppUserRepository;
import com.example.booking.auth.repository.EmailOtpRepository;
import com.example.booking.auth.repository.RefreshTokenRepository;
import com.example.booking.booking.repository.BookingEventRepository;
import com.example.booking.booking.repository.BookingRepository;
import com.example.booking.customerflag.repository.CustomerFlagRepository;
import com.example.booking.notification.repository.EmailOutboxRepository;
import com.example.booking.payment.repository.PaymentRepository;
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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CustomerFlagAndNoShowIntegrationTest {

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private CustomerFlagRepository customerFlagRepository;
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
        customerFlagRepository.deleteAll();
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
    void noShowFlagEnforcementBlockAndRequireDepositWithTenantIsolation_endToEnd() throws Exception {
        LocalDate targetDate = LocalDate.now(VN_ZONE).plusDays(2);
        short targetDayOfWeek = (short) targetDate.getDayOfWeek().getValue();

        // Both Tenant A and Tenant B configure depositPercent = 0 (no deposit by default)
        VenueFixture tenantA = setupZeroDepositVenue("flag-a@fitzone.vn", "fitzone-flag-a", targetDayOfWeek);
        VenueFixture tenantB = setupZeroDepositVenue("flag-b@other.vn", "other-flag-b", targetDayOfWeek);
        String staffTokenA = createStaffAndLogin(tenantA.tenantId(), "staff-flag-a@fitzone.vn");
        String customerToken = registerAndLoginCustomer("noshow-guest@example.com");

        // Configure bank account on Tenant A so forced VietQR deposit can be initialized
        mockMvc.perform(put("/api/v1/owner/venues/" + tenantA.venueId() + "/bank-account")
                        .header("Authorization", "Bearer " + tenantA.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"bankBin": "970422", "bankAccountNo": "462005492005", "bankAccountName": "FITZONE A"}
                                """))
                .andExpect(status().isOk());

        // 1. Staff creates a counter booking for guest 0912345678, then marks NO_SHOW
        MvcResult staffBookingRes = mockMvc.perform(post("/api/v1/manage/venues/" + tenantA.venueId() + "/bookings")
                        .header("Authorization", "Bearer " + staffTokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceId": "%s",
                                  "date": "%s",
                                  "startTime": "15:00",
                                  "endTime": "16:00",
                                  "guestName": "Khách Hay Bùng",
                                  "guestPhone": "0912345678",
                                  "guestEmail": "noshow@example.com"
                                }
                                """.formatted(tenantA.courtId(), targetDate)))
                .andExpect(status().isCreated())
                .andReturn();
        String firstBookingId = objectMapper.readTree(staffBookingRes.getResponse().getContentAsString())
                .path("data").path("id").asString();

        mockMvc.perform(post("/api/v1/manage/bookings/" + firstBookingId + "/no-show")
                        .header("Authorization", "Bearer " + staffTokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reason": "Không đến sân, không nghe máy"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("NO_SHOW"))
                .andExpect(jsonPath("$.data.customerFlag.action").value("REQUIRE_DEPOSIT"))
                .andExpect(jsonPath("$.data.customerFlag.noShowCount").value(1));

        // 2. Marking NO_SHOW again is rejected with 409 INVALID_BOOKING_STATUS
        mockMvc.perform(post("/api/v1/manage/bookings/" + firstBookingId + "/no-show")
                        .header("Authorization", "Bearer " + staffTokenA))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_BOOKING_STATUS"));

        // 3. Flagged customer holds 16:00-17:00 on Tenant A (0% deposit venue) WITH phone -> forced 50% deposit (40,000)
        MvcResult forcedHoldRes = mockMvc.perform(post("/api/v1/public/bookings/hold")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceId": "%s",
                                  "date": "%s",
                                  "startTime": "16:00",
                                  "endTime": "17:00",
                                  "guestPhone": "0912 345 678"
                                }
                                """.formatted(tenantA.courtId(), targetDate)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.priceTotal").value(80000))
                .andExpect(jsonPath("$.data.depositRequired").value(40000))
                .andExpect(jsonPath("$.data.depositPercent").value(50))
                .andReturn();
        JsonNode forcedHoldData = objectMapper.readTree(forcedHoldRes.getResponse().getContentAsString()).path("data");
        mockMvc.perform(post("/api/v1/public/bookings/" + forcedHoldData.path("id").asString() + "/release")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"holdToken\":\"" + forcedHoldData.path("holdToken").asString() + "\"}"))
                .andExpect(status().isOk());

        // 4. Anonymous guest holds 16:00-17:00 WITHOUT contact (deposit=0), then enters flagged phone on /confirm ->
        //    dynamically upgrades depositRequired=40000 & blocks with 400 DEPOSIT_PAYMENT_REQUIRED, then VIETQR works!
        MvcResult anonHoldRes = mockMvc.perform(post("/api/v1/public/bookings/hold")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceId": "%s",
                                  "date": "%s",
                                  "startTime": "16:00",
                                  "endTime": "17:00"
                                }
                                """.formatted(tenantA.courtId(), targetDate)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.depositRequired").value(0))
                .andReturn();
        JsonNode anonHold = objectMapper.readTree(anonHoldRes.getResponse().getContentAsString()).path("data");
        String anonBookingId = anonHold.path("id").asString();
        String anonHoldToken = anonHold.path("holdToken").asString();

        mockMvc.perform(post("/api/v1/public/bookings/" + anonBookingId + "/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "holdToken": "%s",
                                  "guestName": "Khách Hay Bùng",
                                  "guestPhone": "0912345678"
                                }
                                """.formatted(anonHoldToken)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("DEPOSIT_PAYMENT_REQUIRED"));

        // Initializing VIETQR deposit on that upgraded hold produces QR for 40,000 VND
        mockMvc.perform(post("/api/v1/public/bookings/" + anonBookingId + "/payments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "holdToken": "%s",
                                  "method": "VIETQR",
                                  "kind": "DEPOSIT"
                                }
                                """.formatted(anonHoldToken)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.amount").value(40000))
                .andExpect(jsonPath("$.data.qrCode").isNotEmpty());

        mockMvc.perform(post("/api/v1/public/bookings/" + anonBookingId + "/release")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"holdToken\":\"" + anonHoldToken + "\"}"))
                .andExpect(status().isOk());

        // 5. Same customer books on Tenant B (no flag in Tenant B) -> depositRequired stays 0 & confirms immediately!
        MvcResult tenantBHoldRes = mockMvc.perform(post("/api/v1/public/bookings/hold")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceId": "%s",
                                  "date": "%s",
                                  "startTime": "16:00",
                                  "endTime": "17:00",
                                  "guestPhone": "0912345678"
                                }
                                """.formatted(tenantB.courtId(), targetDate)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.depositRequired").value(0))
                .andReturn();
        JsonNode tenantBHold = objectMapper.readTree(tenantBHoldRes.getResponse().getContentAsString()).path("data");
        mockMvc.perform(post("/api/v1/public/bookings/" + tenantBHold.path("id").asString() + "/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "holdToken": "%s",
                                  "guestName": "Khách Ở Tenant B",
                                  "guestPhone": "0912345678"
                                }
                                """.formatted(tenantBHold.path("holdToken").asString())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.booking.status").value("CONFIRMED"));

        // 6. Owner A lists customer flags & upgrades flag to BLOCK
        MvcResult listFlagsRes = mockMvc.perform(get("/api/v1/manage/customer-flags")
                        .header("Authorization", "Bearer " + tenantA.ownerToken())
                        .param("action", "REQUIRE_DEPOSIT")
                        .param("q", "0912345678"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andReturn();
        String flagId = objectMapper.readTree(listFlagsRes.getResponse().getContentAsString())
                .path("data").get(0).path("id").asString();

        mockMvc.perform(put("/api/v1/manage/customer-flags/" + flagId)
                        .header("Authorization", "Bearer " + tenantA.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "noshow@example.com",
                                  "phone": "0912345678",
                                  "action": "BLOCK",
                                  "noShowCount": 2,
                                  "reason": "Chặn đặt sân vĩnh viễn"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.action").value("BLOCK"))
                .andExpect(jsonPath("$.data.noShowCount").value(2));

        // 7. BLOCK enforcement at hold time (with phone) -> 403 CUSTOMER_BLOCKED
        mockMvc.perform(post("/api/v1/public/bookings/hold")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceId": "%s",
                                  "date": "%s",
                                  "startTime": "17:00",
                                  "endTime": "18:00",
                                  "guestPhone": "0912345678"
                                }
                                """.formatted(tenantA.courtId(), targetDate)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CUSTOMER_BLOCKED"));

        // 8. BLOCK enforcement when anonymous guest tries to bypass at /confirm -> 403 CUSTOMER_BLOCKED & slot released!
        MvcResult bypassHoldRes = mockMvc.perform(post("/api/v1/public/bookings/hold")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceId": "%s",
                                  "date": "%s",
                                  "startTime": "17:00",
                                  "endTime": "18:00"
                                }
                                """.formatted(tenantA.courtId(), targetDate)))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode bypassHold = objectMapper.readTree(bypassHoldRes.getResponse().getContentAsString()).path("data");

        mockMvc.perform(post("/api/v1/public/bookings/" + bypassHold.path("id").asString() + "/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "holdToken": "%s",
                                  "guestName": "Khách Bị Chặn",
                                  "guestPhone": "0912345678"
                                }
                                """.formatted(bypassHold.path("holdToken").asString())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CUSTOMER_BLOCKED"));

        // Verify slot 17:00-18:00 was immediately freed (AVAILABLE) for legitimate customers
        mockMvc.perform(get("/api/v1/public/venues/fitzone-flag-a/availability")
                        .param("date", targetDate.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resources[0].slots[2].status").value("AVAILABLE"));

        // 9. Multi-tenant isolation & RBAC on /manage/customer-flags
        mockMvc.perform(get("/api/v1/manage/customer-flags")
                        .header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(delete("/api/v1/manage/customer-flags/" + flagId)
                        .header("Authorization", "Bearer " + tenantB.ownerToken()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CUSTOMER_FLAG_NOT_FOUND"));

        // 10. Deleting flag in Tenant A restores booking access immediately
        mockMvc.perform(delete("/api/v1/manage/customer-flags/" + flagId)
                        .header("Authorization", "Bearer " + tenantA.ownerToken()))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/public/bookings/hold")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceId": "%s",
                                  "date": "%s",
                                  "startTime": "17:00",
                                  "endTime": "18:00",
                                  "guestPhone": "0912345678"
                                }
                                """.formatted(tenantA.courtId(), targetDate)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.depositRequired").value(0));
    }

    private record VenueFixture(UUID tenantId, String ownerToken, String venueId, String courtId) {
    }

    private VenueFixture setupZeroDepositVenue(String email, String slug, short openDayOfWeek) throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "Password123", "fullName": "Owner Flag"}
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
                        .header("Authorization", "Bearer " + loginData.path("accessToken").asString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Tenant " + slug + "\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        UUID tenantId = UUID.fromString(objectMapper.readTree(tenantRes.getResponse().getContentAsString())
                .path("data").path("id").asString());

        MvcResult refreshRes = mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + loginData.path("refreshToken").asString() + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String ownerToken = objectMapper.readTree(refreshRes.getResponse().getContentAsString())
                .path("data").path("accessToken").asString();

        MvcResult venueRes = mockMvc.perform(post("/api/v1/owner/venues")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "slug": "%s",
                                  "name": "Venue %s",
                                  "address": "123 Nguyễn Trãi",
                                  "city": "Hà Nội",
                                  "openingHours": [
                                    {"dayOfWeek": %d, "openTime": "15:00", "closeTime": "21:00"}
                                  ]
                                }
                                """.formatted(slug, slug, openDayOfWeek)))
                .andExpect(status().isCreated())
                .andReturn();
        String venueId = objectMapper.readTree(venueRes.getResponse().getContentAsString())
                .path("data").path("id").asString();

        MvcResult courtRes = mockMvc.perform(post("/api/v1/owner/venues/" + venueId + "/resources")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"resourceTypeId": "%s", "name": "Sân 01", "capacity": 4}
                                """.formatted(badmintonType.getId())))
                .andExpect(status().isCreated())
                .andReturn();
        String courtId = objectMapper.readTree(courtRes.getResponse().getContentAsString())
                .path("data").path("id").asString();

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
                                  "depositPercent": 0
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
                                  "endTime": "21:00",
                                  "pricePerHour": 80000
                                }
                                """.formatted(badmintonType.getId())))
                .andExpect(status().isCreated());

        return new VenueFixture(tenantId, ownerToken, venueId, courtId);
    }

    private String createStaffAndLogin(UUID tenantId, String email) throws Exception {
        appUserRepository.save(AppUser.builder()
                .tenantId(tenantId)
                .email(email)
                .passwordHash(passwordEncoder.encode("Password123"))
                .fullName("Lễ Tân No-Show")
                .role(UserRole.STAFF)
                .status(UserStatus.ACTIVE)
                .build());

        MvcResult loginRes = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "Password123"}
                                """.formatted(email)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(loginRes.getResponse().getContentAsString())
                .path("data").path("accessToken").asString();
    }

    private String registerAndLoginCustomer(String email) throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "Password123", "fullName": "Customer Flag"}
                                """.formatted(email)))
                .andExpect(status().isCreated());

        MvcResult loginRes = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "Password123"}
                                """.formatted(email)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(loginRes.getResponse().getContentAsString())
                .path("data").path("accessToken").asString();
    }
}
