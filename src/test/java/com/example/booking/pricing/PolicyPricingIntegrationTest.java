package com.example.booking.pricing;

import com.example.booking.auth.repository.AppUserRepository;
import com.example.booking.auth.repository.EmailOtpRepository;
import com.example.booking.auth.repository.RefreshTokenRepository;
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

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PolicyPricingIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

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
    void policyCrudPricingRulesPreviewAndTenantIsolation_endToEnd() throws Exception {
        String ownerAToken = registerOnboardAndGetOwnerToken("policy-a@fitzone.vn", "Owner A", "FitZone");
        String venueAId = createVenue(ownerAToken, "fitzone-policy", "FitZone Policy");
        String court1Id = createResource(ownerAToken, venueAId, badmintonType.getId().toString(), "Sân 01");

        // 1. Upsert BookingPolicy with 30% deposit & 15 min hold
        mockMvc.perform(put("/api/v1/owner/venues/" + venueAId + "/policies/" + badmintonType.getId())
                        .header("Authorization", "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "requireLogin": false,
                                  "holdMinutes": 15,
                                  "minDurationMinutes": 60,
                                  "maxDurationMinutes": 240,
                                  "maxHoursPerWeek": 12.0,
                                  "minAdvanceMinutes": 30,
                                  "maxAdvanceDays": 14,
                                  "freeCancelHours": 4,
                                  "depositPercent": 30
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.holdMinutes").value(15))
                .andExpect(jsonPath("$.data.depositPercent").value(30))
                .andExpect(jsonPath("$.data.resourceTypeCode").value("BADMINTON"));

        // 2. Create Off-Peak (06:00-17:00 = 80k) and Peak (17:00-22:00 = 120k) rules
        mockMvc.perform(post("/api/v1/owner/venues/" + venueAId + "/pricing-rules")
                        .header("Authorization", "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceTypeId": "%s",
                                  "name": "Giờ thường",
                                  "daysOfWeek": [1, 2, 3, 4, 5, 6, 7],
                                  "startTime": "06:00",
                                  "endTime": "17:00",
                                  "pricePerHour": 80000,
                                  "priority": 0
                                }
                                """.formatted(badmintonType.getId())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.pricePerHour").value(80000))
                .andExpect(jsonPath("$.data.daysOfWeek.length()").value(7));

        MvcResult peakCreated = mockMvc.perform(post("/api/v1/owner/venues/" + venueAId + "/pricing-rules")
                        .header("Authorization", "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceTypeId": "%s",
                                  "name": "Giờ vàng buổi tối",
                                  "daysOfWeek": [1, 2, 3, 4, 5, 6, 7],
                                  "startTime": "17:00",
                                  "endTime": "22:00",
                                  "pricePerHour": 120000,
                                  "priority": 10
                                }
                                """.formatted(badmintonType.getId())))
                .andExpect(status().isCreated())
                .andReturn();

        String peakRuleId = objectMapper
                .readTree(peakCreated.getResponse().getContentAsString())
                .path("data").path("id").asText();

        // 3. Preview price for straddling slot 16:00 - 18:30 -> 80k + 180k = 260k, 30% deposit = 78k
        mockMvc.perform(post("/api/v1/owner/venues/" + venueAId + "/pricing-rules/preview")
                        .header("Authorization", "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceId": "%s",
                                  "date": "2026-06-18",
                                  "startTime": "16:00",
                                  "endTime": "18:30"
                                }
                                """.formatted(court1Id)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.priceTotal").value(260000))
                .andExpect(jsonPath("$.data.depositRequired").value(78000))
                .andExpect(jsonPath("$.data.depositPercent").value(30))
                .andExpect(jsonPath("$.data.priceBreakdown.length()").value(2));

        // 4. Tenant B cannot read or mutate Tenant A's policies or pricing rules
        String ownerBToken = registerOnboardAndGetOwnerToken("policy-b@other.vn", "Owner B", "Other Arena");

        mockMvc.perform(get("/api/v1/owner/venues/" + venueAId + "/policies")
                        .header("Authorization", "Bearer " + ownerBToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("VENUE_NOT_FOUND"));

        mockMvc.perform(delete("/api/v1/owner/venues/" + venueAId + "/pricing-rules/" + peakRuleId)
                        .header("Authorization", "Bearer " + ownerBToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("VENUE_NOT_FOUND"));
    }

    private record Tokens(String accessToken, String refreshToken) {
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
        Tokens initial = new Tokens(data.path("accessToken").asText(), data.path("refreshToken").asText());

        mockMvc.perform(post("/api/v1/owner/tenant")
                        .header("Authorization", "Bearer " + initial.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + tenantName + "\"}"))
                .andExpect(status().isCreated());

        MvcResult refreshRes = mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + initial.refreshToken() + "\"}"))
                .andExpect(status().isOk())
                .andReturn();

        return objectMapper
                .readTree(refreshRes.getResponse().getContentAsString())
                .path("data").path("accessToken").asText();
    }

    private String createVenue(String ownerToken, String slug, String name) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/owner/venues")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"slug": "%s", "name": "%s", "address": "123 Đường A", "city": "Hà Nội"}
                                """.formatted(slug, name)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).path("data").path("id").asText();
    }

    private String createResource(String ownerToken, String venueId, String typeId, String name) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/owner/venues/" + venueId + "/resources")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"resourceTypeId": "%s", "name": "%s", "capacity": 4}
                                """.formatted(typeId, name)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).path("data").path("id").asText();
    }
}
