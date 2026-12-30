package com.example.booking.tenant;

import com.example.booking.auth.repository.AppUserRepository;
import com.example.booking.auth.repository.EmailOtpRepository;
import com.example.booking.auth.repository.RefreshTokenRepository;
import com.example.booking.tenant.repository.TenantRepository;
import com.example.booking.venue.repository.VenueOpeningHoursRepository;
import com.example.booking.venue.repository.VenueRepository;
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
class TenantVenueIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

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

    @BeforeEach
    void cleanDatabase() {
        venueOpeningHoursRepository.deleteAll();
        venueRepository.deleteAll();
        refreshTokenRepository.deleteAll();
        emailOtpRepository.deleteAll();
        appUserRepository.deleteAll();
        tenantRepository.deleteAll();
    }

    @Test
    void onboardingVenueAndTenantIsolation_endToEnd() throws Exception {
        // 1. Register & login Owner A -> create Tenant A -> refresh JWT to carry OWNER + tenantId
        String ownerAToken = registerOnboardAndGetOwnerToken("ownera@fitzone.vn", "Owner A", "FitZone Corp");

        // 2. Owner A creates Venue with slug fitzone-nguyen-trai
        MvcResult createVenueRes = mockMvc.perform(post("/api/v1/owner/venues")
                        .header("Authorization", "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "slug": "fitzone-nguyen-trai",
                                  "name": "Sân cầu lông FitZone Nguyễn Trãi",
                                  "address": "123 Nguyễn Trãi",
                                  "district": "Thanh Xuân",
                                  "city": "Hà Nội",
                                  "phone": "0901234567"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.slug").value("fitzone-nguyen-trai"))
                .andExpect(jsonPath("$.data.timezone").value("Asia/Ho_Chi_Minh"))
                .andReturn();

        String venueAId = objectMapper
                .readTree(createVenueRes.getResponse().getContentAsString())
                .path("data").path("id").asText();

        // 3. Owner A configures 7-day opening hours (06:00 - 22:00)
        mockMvc.perform(put("/api/v1/owner/venues/" + venueAId + "/opening-hours")
                        .header("Authorization", "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "hours": [
                                    {"dayOfWeek": 1, "openTime": "06:00", "closeTime": "22:00"},
                                    {"dayOfWeek": 2, "openTime": "06:00", "closeTime": "22:00"},
                                    {"dayOfWeek": 3, "openTime": "06:00", "closeTime": "22:00"},
                                    {"dayOfWeek": 4, "openTime": "06:00", "closeTime": "22:00"},
                                    {"dayOfWeek": 5, "openTime": "06:00", "closeTime": "22:00"},
                                    {"dayOfWeek": 6, "openTime": "07:00", "closeTime": "23:00"},
                                    {"dayOfWeek": 7, "openTime": "07:00", "closeTime": "21:00"}
                                  ]
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(7))
                .andExpect(jsonPath("$.data[0].dayOfWeek").value(1))
                .andExpect(jsonPath("$.data[6].dayOfWeek").value(7));

        // 4. Owner A fetches venue and sees all 7 opening hours persisted
        mockMvc.perform(get("/api/v1/owner/venues/" + venueAId)
                        .header("Authorization", "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.openingHours.length()").value(7));

        // 5. Register & onboard Owner B (separate tenant) -> verify strict multi-tenant isolation
        String ownerBToken = registerOnboardAndGetOwnerToken("ownerb@other.vn", "Owner B", "Other Sports");

        // Owner B cannot read, update, delete, or change opening hours of Owner A's venue
        mockMvc.perform(get("/api/v1/owner/venues/" + venueAId)
                        .header("Authorization", "Bearer " + ownerBToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("VENUE_NOT_FOUND"));

        mockMvc.perform(put("/api/v1/owner/venues/" + venueAId + "/opening-hours")
                        .header("Authorization", "Bearer " + ownerBToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "hours": [
                                    {"dayOfWeek": 1, "openTime": "08:00", "closeTime": "20:00"}
                                  ]
                                }
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("VENUE_NOT_FOUND"));

        // Owner B cannot steal Owner A's globally unique slug
        mockMvc.perform(post("/api/v1/owner/venues")
                        .header("Authorization", "Bearer " + ownerBToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "slug": "fitzone-nguyen-trai",
                                  "name": "Duplicate Slug Venue",
                                  "address": "456 Lê Lợi",
                                  "city": "TP.HCM"
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("VENUE_SLUG_ALREADY_EXISTS"));
    }

    @Test
    void customerWithoutOwnerRole_cannotAccessVenueEndpoints() throws Exception {
        String customerToken = registerAndLogin("customer@example.com", "Customer Only").accessToken();

        mockMvc.perform(post("/api/v1/owner/venues")
                        .header("Authorization", "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "slug": "customer-venue",
                                  "name": "Unauthorized",
                                  "address": "123",
                                  "city": "Hà Nội"
                                }
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void invalidSlugAndOpeningHours_return400() throws Exception {
        String ownerToken = registerOnboardAndGetOwnerToken("val@fitzone.vn", "Val Owner", "Val Corp");

        mockMvc.perform(post("/api/v1/owner/venues")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "slug": "Invalid_Slug!",
                                  "name": "Bad Slug",
                                  "address": "123",
                                  "city": "Hà Nội"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        MvcResult created = mockMvc.perform(post("/api/v1/owner/venues")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "slug": "valid-slug-01",
                                  "name": "Valid Venue",
                                  "address": "123",
                                  "city": "Hà Nội"
                                }
                                """))
                .andExpect(status().isCreated())
                .andReturn();

        String venueId = objectMapper
                .readTree(created.getResponse().getContentAsString())
                .path("data").path("id").asText();

        mockMvc.perform(put("/api/v1/owner/venues/" + venueId + "/opening-hours")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "hours": [
                                    {"dayOfWeek": 1, "openTime": "22:00", "closeTime": "06:00"}
                                  ]
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_OPENING_HOURS"));
    }

    @Test
    void consecutiveVenueUpdates_returnIncrementedVersionAndAllowSecondSave() throws Exception {
        String ownerToken = registerOnboardAndGetOwnerToken("ver@fitzone.vn", "Ver Owner", "Ver Corp");

        MvcResult created = mockMvc.perform(post("/api/v1/owner/venues")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "slug": "version-check-venue",
                                  "name": "Venue V0",
                                  "address": "100 Street",
                                  "city": "Hà Nội"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.version").value(0))
                .andReturn();

        String venueId = objectMapper
                .readTree(created.getResponse().getContentAsString())
                .path("data").path("id").asText();

        // First update with version 0 must return incremented version 1
        MvcResult firstUpdate = mockMvc.perform(put("/api/v1/owner/venues/" + venueId)
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "slug": "version-check-venue",
                                  "name": "Venue V1",
                                  "address": "100 Street",
                                  "city": "Hà Nội",
                                  "status": "ACTIVE",
                                  "version": 0
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Venue V1"))
                .andExpect(jsonPath("$.data.version").value(1))
                .andReturn();

        long versionAfterFirst = objectMapper
                .readTree(firstUpdate.getResponse().getContentAsString())
                .path("data").path("version").asLong();

        // Second consecutive update using returned version must succeed (no false 409)
        mockMvc.perform(put("/api/v1/owner/venues/" + venueId)
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "slug": "version-check-venue",
                                  "name": "Venue V2",
                                  "address": "200 Street",
                                  "city": "Hà Nội",
                                  "status": "ACTIVE",
                                  "version": %d
                                }
                                """.formatted(versionAfterFirst)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Venue V2"))
                .andExpect(jsonPath("$.data.version").value(2));

        // Stale version 0 must still be rejected with 409
        mockMvc.perform(put("/api/v1/owner/venues/" + venueId)
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "slug": "version-check-venue",
                                  "name": "Stale Update",
                                  "address": "300 Street",
                                  "city": "Hà Nội",
                                  "status": "ACTIVE",
                                  "version": 0
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"));
    }

    @Test
    void bankAccountConfig_supportsCrudNormalizationTenantIsolationAndOptimisticLock() throws Exception {
        String ownerAToken = registerOnboardAndGetOwnerToken("bank-a@fitzone.vn", "Owner Bank A", "FitZone Bank A");
        String ownerBToken = registerOnboardAndGetOwnerToken("bank-b@fitzone.vn", "Owner Bank B", "FitZone Bank B");

        MvcResult created = mockMvc.perform(post("/api/v1/owner/venues")
                        .header("Authorization", "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "slug": "fitzone-bank-test",
                                  "name": "FitZone Bank Test",
                                  "address": "123 Nguyễn Trãi",
                                  "city": "Hà Nội"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.bankConfigured").value(false))
                .andReturn();

        String venueId = objectMapper
                .readTree(created.getResponse().getContentAsString())
                .path("data").path("id").asText();

        // 1. Initial GET shows unconfigured bank account
        mockMvc.perform(get("/api/v1/owner/venues/" + venueId + "/bank-account")
                        .header("Authorization", "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.configured").value(false))
                .andExpect(jsonPath("$.data.bankBin").isEmpty());

        // 2. Owner A configures MB Bank account with spaces & lowercase name -> normalized
        MvcResult updated = mockMvc.perform(put("/api/v1/owner/venues/" + venueId + "/bank-account")
                        .header("Authorization", "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "bankBin": "970422",
                                  "bankAccountNo": "4620 0549 2005",
                                  "bankAccountName": "le anh quan",
                                  "version": 0
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.configured").value(true))
                .andExpect(jsonPath("$.data.bankBin").value("970422"))
                .andExpect(jsonPath("$.data.bankShortName").value("MB"))
                .andExpect(jsonPath("$.data.bankAccountNo").value("462005492005"))
                .andExpect(jsonPath("$.data.bankAccountName").value("LE ANH QUAN"))
                .andExpect(jsonPath("$.data.version").value(1))
                .andReturn();

        long currentVersion = objectMapper
                .readTree(updated.getResponse().getContentAsString())
                .path("data").path("version").asLong();

        // 3. Venue detail also reflects bankConfigured = true
        mockMvc.perform(get("/api/v1/owner/venues/" + venueId)
                        .header("Authorization", "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.bankConfigured").value(true))
                .andExpect(jsonPath("$.data.bankBin").value("970422"))
                .andExpect(jsonPath("$.data.bankAccountNo").value("462005492005"));

        // 4. Owner B (different tenant) cannot view or modify Owner A's bank account
        mockMvc.perform(get("/api/v1/owner/venues/" + venueId + "/bank-account")
                        .header("Authorization", "Bearer " + ownerBToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("VENUE_NOT_FOUND"));

        mockMvc.perform(put("/api/v1/owner/venues/" + venueId + "/bank-account")
                        .header("Authorization", "Bearer " + ownerBToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "bankBin": "970436",
                                  "bankAccountNo": "9999999999",
                                  "bankAccountName": "ATTACKER"
                                }
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("VENUE_NOT_FOUND"));

        // 5. Invalid BIN rejected with 400
        mockMvc.perform(put("/api/v1/owner/venues/" + venueId + "/bank-account")
                        .header("Authorization", "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "bankBin": "ABC",
                                  "bankAccountNo": "462005492005",
                                  "bankAccountName": "LE ANH QUAN",
                                  "version": %d
                                }
                                """.formatted(currentVersion)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        // 6. DELETE clears bank config cleanly
        mockMvc.perform(delete("/api/v1/owner/venues/" + venueId + "/bank-account")
                        .header("Authorization", "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.configured").value(false))
                .andExpect(jsonPath("$.data.bankBin").isEmpty());
    }

    private record Tokens(String accessToken, String refreshToken) {
    }

    private Tokens registerAndLogin(String email, String fullName) throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "%s",
                                  "password": "Password123",
                                  "fullName": "%s"
                                }
                                """.formatted(email, fullName)))
                .andExpect(status().isCreated());

        MvcResult loginResult = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "%s",
                                  "password": "Password123"
                                }
                                """.formatted(email)))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode data = objectMapper.readTree(loginResult.getResponse().getContentAsString()).path("data");
        return new Tokens(data.path("accessToken").asText(), data.path("refreshToken").asText());
    }

    private String registerOnboardAndGetOwnerToken(String email, String fullName, String tenantName) throws Exception {
        Tokens initial = registerAndLogin(email, fullName);

        mockMvc.perform(post("/api/v1/owner/tenant")
                        .header("Authorization", "Bearer " + initial.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "%s"
                                }
                                """.formatted(tenantName)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.planCode").value("FREE"));

        MvcResult refreshRes = mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + initial.refreshToken() + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.role").value("OWNER"))
                .andExpect(jsonPath("$.data.user.tenantId").isNotEmpty())
                .andReturn();

        return objectMapper
                .readTree(refreshRes.getResponse().getContentAsString())
                .path("data").path("accessToken").asText();
    }
}
