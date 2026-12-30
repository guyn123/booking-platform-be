package com.example.booking.payment;

import com.example.booking.auth.repository.AppUserRepository;
import com.example.booking.auth.repository.EmailOtpRepository;
import com.example.booking.auth.repository.RefreshTokenRepository;
import com.example.booking.booking.repository.BookingEventRepository;
import com.example.booking.booking.repository.BookingRepository;
import com.example.booking.notification.repository.EmailOutboxRepository;
import com.example.booking.payment.gateway.PayOsGatewayClient;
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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDate;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "app.payment.payos.enabled=true",
        "app.payment.payos.client-id=test-client-id",
        "app.payment.payos.api-key=test-api-key",
        "app.payment.payos.checksum-key=test-checksum-key-123456",
        "app.payment.vnpay.enabled=true",
        "app.payment.vnpay.tmn-code=TESTTMN01",
        "app.payment.vnpay.hash-secret=VNPAYSECRET1234567890"
})
class PaymentGatewayEnabledIntegrationTest {

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @MockitoBean
    private PayOsGatewayClient payOsGatewayClient;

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
    void whenPayOsAndVnPayConfigured_routesVietQrToPayOsAndBuildsSignedVnPayUrl() throws Exception {
        LocalDate targetDate = LocalDate.now(VN_ZONE).plusDays(2);
        short targetDayOfWeek = (short) targetDate.getDayOfWeek().getValue();
        String courtId = setupVenueAndCourt("gw-owner@fitzone.vn", "fitzone-gw-e2e", targetDayOfWeek);

        MvcResult holdRes = mockMvc.perform(post("/api/v1/public/bookings/hold")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceId": "%s",
                                  "date": "%s",
                                  "startTime": "17:00",
                                  "endTime": "18:00"
                                }
                                """.formatted(courtId, targetDate)))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode holdData = objectMapper.readTree(holdRes.getResponse().getContentAsString()).path("data");
        String bookingId = holdData.path("id").asText();
        String bookingCode = holdData.path("code").asText();
        String holdToken = holdData.path("holdToken").asText();

        when(payOsGatewayClient.createPaymentLink(any())).thenAnswer(inv -> {
            PayOsGatewayClient.PayOsCreateLinkCommand cmd = inv.getArgument(0);
            assertThat(cmd.description()).contains(bookingCode);
            assertThat(cmd.amount()).isEqualTo(36000L);
            return new PayOsGatewayClient.PayOsPaymentLinkResult(
                    cmd.orderCode(),
                    "payos_link_999",
                    "https://pay.payos.vn/web/payos_link_999",
                    "000201010212PAYOSMOCK63041234",
                    "970422",
                    "462005492005",
                    "LE ANH QUAN",
                    "PENDING"
            );
        });

        // 1. VIETQR routes to payOS (even when venue bank columns are empty)
        mockMvc.perform(post("/api/v1/public/bookings/" + bookingId + "/payments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "holdToken": "%s",
                                  "method": "VIETQR",
                                  "guestName": "Lê Anh Quân",
                                  "guestPhone": "0912345678"
                                }
                                """.formatted(holdToken)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.provider").value("PAYOS"))
                .andExpect(jsonPath("$.data.amount").value(36000))
                .andExpect(jsonPath("$.data.qrCode").value("000201010212PAYOSMOCK63041234"))
                .andExpect(jsonPath("$.data.checkoutUrl").value("https://pay.payos.vn/web/payos_link_999"))
                .andExpect(jsonPath("$.data.bankShortName").value("MB"));

        // 2. VNPAY generates signed checkoutUrl
        MvcResult vnpayRes = mockMvc.perform(post("/api/v1/public/bookings/" + bookingId + "/payments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "holdToken": "%s",
                                  "method": "VNPAY",
                                  "kind": "FULL"
                                }
                                """.formatted(holdToken)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.provider").value("VNPAY"))
                .andExpect(jsonPath("$.data.amount").value(120000))
                .andReturn();

        String checkoutUrl = objectMapper.readTree(vnpayRes.getResponse().getContentAsString())
                .path("data").path("checkoutUrl").asText();
        assertThat(checkoutUrl)
                .startsWith("https://sandbox.vnpayment.vn/paymentv2/vpcpay.html?")
                .contains("vnp_Amount=12000000")
                .contains("&vnp_SecureHash=");
    }

    private String setupVenueAndCourt(String email, String slug, short openDayOfWeek) throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "Password123", "fullName": "Owner GW"}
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
                        .content("{\"name\":\"FitZone GW Tenant\"}"))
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
                                  "name": "FitZone GW",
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
