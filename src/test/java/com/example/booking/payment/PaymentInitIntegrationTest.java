package com.example.booking.payment;

import com.example.booking.auth.entity.AppUser;
import com.example.booking.auth.entity.enums.UserRole;
import com.example.booking.auth.entity.enums.UserStatus;
import com.example.booking.auth.repository.AppUserRepository;
import com.example.booking.auth.repository.EmailOtpRepository;
import com.example.booking.auth.repository.RefreshTokenRepository;
import com.example.booking.booking.repository.BookingEventRepository;
import com.example.booking.booking.repository.BookingRepository;
import com.example.booking.notification.repository.EmailOutboxRepository;
import com.example.booking.payment.repository.PaymentRepository;
import com.example.booking.payment.util.VietQrPayloadBuilder;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PaymentInitIntegrationTest {

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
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
    void bankCatalogAndPublicDirectVietQrAndManagePaymentLifecycle_endToEnd() throws Exception {
        // 1. Public bank catalog is accessible without authentication
        mockMvc.perform(get("/api/v1/public/payments/banks"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].bin").value("970422"))
                .andExpect(jsonPath("$.data[0].shortName").value("MB"));

        LocalDate targetDate = LocalDate.now(VN_ZONE).plusDays(2);
        short targetDayOfWeek = (short) targetDate.getDayOfWeek().getValue();
        VenueFixture fixture = setupVenueAndCourt("pay-owner@fitzone.vn", "fitzone-pay-e2e", targetDayOfWeek);

        // 2. Customer creates a 2-hour hold (16:00-18:00 -> 200,000 VND, 30% deposit = 60,000 VND)
        MvcResult holdRes = mockMvc.perform(post("/api/v1/public/bookings/hold")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceId": "%s",
                                  "date": "%s",
                                  "startTime": "16:00",
                                  "endTime": "18:00"
                                }
                                """.formatted(fixture.courtId(), targetDate)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.priceTotal").value(200000))
                .andExpect(jsonPath("$.data.depositRequired").value(60000))
                .andReturn();

        JsonNode holdData = objectMapper.readTree(holdRes.getResponse().getContentAsString()).path("data");
        String bookingId = holdData.path("id").asText();
        String bookingCode = holdData.path("code").asText();
        String holdToken = holdData.path("holdToken").asText();

        // 3. Before venue bank is configured, direct VIETQR init fails with 400 VENUE_BANK_NOT_CONFIGURED
        mockMvc.perform(post("/api/v1/public/bookings/" + bookingId + "/payments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "holdToken": "%s",
                                  "method": "VIETQR",
                                  "guestName": "Nguyễn Minh",
                                  "guestPhone": "0912345678"
                                }
                                """.formatted(holdToken)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VENUE_BANK_NOT_CONFIGURED"));

        // 4. Owner configures MB Bank account on the venue
        mockMvc.perform(put("/api/v1/owner/venues/" + fixture.venueId() + "/bank-account")
                        .header("Authorization", "Bearer " + fixture.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "bankBin": "970422",
                                  "bankAccountNo": "4620 0549 2005",
                                  "bankAccountName": "le anh quan"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.configured").value(true));

        // 5. Wrong holdToken rejected with 403 INVALID_HOLD_TOKEN
        mockMvc.perform(post("/api/v1/public/bookings/" + bookingId + "/payments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "holdToken": "wrong-token",
                                  "method": "VIETQR",
                                  "guestName": "Nguyễn Minh",
                                  "guestPhone": "0912345678"
                                }
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("INVALID_HOLD_TOKEN"));

        // 6. Valid public VIETQR deposit init returns 201 Created with valid EMVCo QR containing booking code
        MvcResult payRes = mockMvc.perform(post("/api/v1/public/bookings/" + bookingId + "/payments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "holdToken": "%s",
                                  "method": "VIETQR",
                                  "guestName": "Nguyễn Minh",
                                  "guestPhone": "0912345678",
                                  "guestEmail": "minh@example.com"
                                }
                                """.formatted(holdToken)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.kind").value("DEPOSIT"))
                .andExpect(jsonPath("$.data.method").value("VIETQR"))
                .andExpect(jsonPath("$.data.amount").value(60000))
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.provider").value("DIRECT_VIETQR"))
                .andExpect(jsonPath("$.data.bankBin").value("970422"))
                .andExpect(jsonPath("$.data.bankShortName").value("MB"))
                .andExpect(jsonPath("$.data.bankAccountNo").value("462005492005"))
                .andExpect(jsonPath("$.data.bankAccountName").value("LE ANH QUAN"))
                .andExpect(jsonPath("$.data.reused").value(false))
                .andReturn();

        JsonNode payData = objectMapper.readTree(payRes.getResponse().getContentAsString()).path("data");
        String paymentId = payData.path("id").asText();
        String qrCode = payData.path("qrCode").asText();
        assertThat(qrCode).startsWith("000201010212").contains(bookingCode).contains("540560000");
        String crcPrefix = qrCode.substring(0, qrCode.length() - 4);
        assertThat(qrCode.substring(qrCode.length() - 4))
                .isEqualTo(VietQrPayloadBuilder.crc16CcittFalse(crcPrefix));

        // 7. Re-invoking same payment init reuses existing PENDING payment (200 OK, no duplicate row)
        mockMvc.perform(post("/api/v1/public/bookings/" + bookingId + "/payments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "holdToken": "%s",
                                  "method": "VIETQR"
                                }
                                """.formatted(holdToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(paymentId))
                .andExpect(jsonPath("$.data.reused").value(true));

        assertThat(paymentRepository.findAllByBookingIdOrderByCreatedAtDesc(UUID.fromString(bookingId))).hasSize(1);

        // 8. Public GET payments with valid holdToken lists payment; invalid token returns 403
        mockMvc.perform(get("/api/v1/public/bookings/" + bookingId + "/payments")
                        .param("holdToken", holdToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(paymentId));

        mockMvc.perform(get("/api/v1/public/bookings/" + bookingId + "/payments")
                        .param("holdToken", "invalid"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("INVALID_HOLD_TOKEN"));

        // 9. Unconfigured VNPAY returns 400 PAYMENT_METHOD_NOT_CONFIGURED; CASH for online deposit returns 400
        mockMvc.perform(post("/api/v1/public/bookings/" + bookingId + "/payments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "holdToken": "%s",
                                  "method": "VNPAY"
                                }
                                """.formatted(holdToken)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PAYMENT_METHOD_NOT_CONFIGURED"));

        mockMvc.perform(post("/api/v1/public/bookings/" + bookingId + "/payments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "holdToken": "%s",
                                  "method": "CASH"
                                }
                                """.formatted(holdToken)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PAYMENT_METHOD"));

        // 10. Create STAFF in same tenant + Owner B in another tenant + CUSTOMER to verify RBAC & isolation
        String staffToken = createStaffAndLogin(fixture.tenantId(), "staff-pay@fitzone.vn");
        String otherOwnerToken = setupVenueAndCourt("other-pay@other.vn", "other-pay-e2e", targetDayOfWeek).ownerToken();
        String customerToken = registerAndLoginCustomer("cust-pay@example.com");

        // STAFF cannot change bank account (OWNER only)
        mockMvc.perform(put("/api/v1/owner/venues/" + fixture.venueId() + "/bank-account")
                        .header("Authorization", "Bearer " + staffToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "bankBin": "970436",
                                  "bankAccountNo": "1111222233",
                                  "bankAccountName": "STAFF TRY"
                                }
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        // STAFF CAN initialize CASH payment at counter & list booking payments
        mockMvc.perform(post("/api/v1/manage/bookings/" + bookingId + "/payments")
                        .header("Authorization", "Bearer " + staffToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "method": "CASH",
                                  "kind": "FULL",
                                  "note": "Khách hẹn trả tiền mặt tại quầy"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.method").value("CASH"))
                .andExpect(jsonPath("$.data.kind").value("FULL"))
                .andExpect(jsonPath("$.data.amount").value(200000))
                .andExpect(jsonPath("$.data.provider").value("CASH"));

        mockMvc.perform(get("/api/v1/manage/bookings/" + bookingId + "/payments")
                        .header("Authorization", "Bearer " + staffToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2));

        // CUSTOMER blocked from manage payments
        mockMvc.perform(get("/api/v1/manage/bookings/" + bookingId + "/payments")
                        .header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        // Other tenant OWNER receives 404 BOOKING_NOT_FOUND
        mockMvc.perform(get("/api/v1/manage/bookings/" + bookingId + "/payments")
                        .header("Authorization", "Bearer " + otherOwnerToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("BOOKING_NOT_FOUND"));
    }

    private record VenueFixture(UUID tenantId, String ownerToken, String venueId, String courtId) {
    }

    private VenueFixture setupVenueAndCourt(String email, String slug, short openDayOfWeek) throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "Password123", "fullName": "Owner Pay"}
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
                        .content("{\"name\":\"FitZone Pay Tenant " + slug + "\"}"))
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
                                  "name": "FitZone Pay",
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

        return new VenueFixture(tenantId, ownerToken, venueId, courtId);
    }

    private String createStaffAndLogin(UUID tenantId, String email) throws Exception {
        appUserRepository.save(AppUser.builder()
                .tenantId(tenantId)
                .email(email)
                .passwordHash(passwordEncoder.encode("Password123"))
                .fullName("Lễ Tân Thanh Toán")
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
                .path("data").path("accessToken").asText();
    }

    private String registerAndLoginCustomer(String email) throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "Password123", "fullName": "Customer Pay"}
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
                .path("data").path("accessToken").asText();
    }
}
