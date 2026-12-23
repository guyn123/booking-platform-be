package com.example.booking.resource;

import com.example.booking.auth.repository.AppUserRepository;
import com.example.booking.auth.repository.EmailOtpRepository;
import com.example.booking.auth.repository.RefreshTokenRepository;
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

import java.util.List;
import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ResourceIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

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

    private ResourceType systemBadminton;
    private ResourceType systemStudyRoom;

    @BeforeEach
    void setUp() {
        resourceRepository.deleteAll();
        resourceTypeRepository.deleteAll();
        venueOpeningHoursRepository.deleteAll();
        venueRepository.deleteAll();
        refreshTokenRepository.deleteAll();
        emailOtpRepository.deleteAll();
        appUserRepository.deleteAll();
        tenantRepository.deleteAll();

        systemBadminton = resourceTypeRepository.save(ResourceType.builder()
                .tenantId(null)
                .code("BADMINTON")
                .name("Cầu lông")
                .category(ResourceCategory.THE_THAO)
                .slotMinutes((short) 60)
                .attributeSchema(List.of(
                        Map.of("key", "surface", "type", "select", "label", "Mặt sân", "options", List.of("Thảm PVC", "Gỗ")),
                        Map.of("key", "indoor", "type", "boolean", "label", "Trong nhà")
                ))
                .sortOrder(1)
                .active(true)
                .build());

        systemStudyRoom = resourceTypeRepository.save(ResourceType.builder()
                .tenantId(null)
                .code("STUDY_ROOM")
                .name("Phòng học nhóm")
                .category(ResourceCategory.HOC_TAP)
                .slotMinutes((short) 60)
                .attributeSchema(List.of(
                        Map.of("key", "projector", "type", "boolean", "label", "Máy chiếu")
                ))
                .sortOrder(2)
                .active(true)
                .build());
    }

    @AfterEach
    void tearDown() {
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
    void resourceCrudQuotaLimitAndMultiTenantIsolation_endToEnd() throws Exception {
        String ownerAToken = registerOnboardAndGetOwnerToken("ownera@courts.vn", "Owner A", "FitZone Arena");
        String venueAId = createVenue(ownerAToken, "fitzone-arena", "FitZone Arena");

        // 1. Owner A lists system resource types and filters by category
        mockMvc.perform(get("/api/v1/owner/resource-types")
                        .header("Authorization", "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].code").value("BADMINTON"))
                .andExpect(jsonPath("$.data[0].system").value(true));

        mockMvc.perform(get("/api/v1/owner/resource-types?category=HOC_TAP")
                        .header("Authorization", "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].code").value("STUDY_ROOM"));

        // 2. Owner A creates a tenant-custom ResourceType; cannot mutate system ResourceType
        MvcResult customTypeRes = mockMvc.perform(post("/api/v1/owner/resource-types")
                        .header("Authorization", "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "vip_pod",
                                  "name": "Phòng họp VIP",
                                  "category": "HOC_TAP",
                                  "slotMinutes": 30,
                                  "attributeSchema": [{"key": "tv", "type": "boolean", "label": "TV 4K"}]
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.code").value("VIP_POD"))
                .andExpect(jsonPath("$.data.system").value(false))
                .andReturn();

        String customTypeId = objectMapper
                .readTree(customTypeRes.getResponse().getContentAsString())
                .path("data").path("id").asText();

        mockMvc.perform(put("/api/v1/owner/resource-types/" + systemBadminton.getId())
                        .header("Authorization", "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "BADMINTON",
                                  "name": "Attempt Hack",
                                  "category": "THE_THAO",
                                  "slotMinutes": 60
                                }
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        // 3. Owner A creates 5 active resources (hitting FREE plan max_resources = 5)
        String firstResourceId = null;
        for (int i = 1; i <= 5; i++) {
            MvcResult created = mockMvc.perform(post("/api/v1/owner/venues/" + venueAId + "/resources")
                            .header("Authorization", "Bearer " + ownerAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "resourceTypeId": "%s",
                                      "name": "Sân 0%d",
                                      "capacity": 4,
                                      "attributes": {"surface": "Thảm PVC", "indoor": true},
                                      "sortOrder": %d
                                    }
                                    """.formatted(systemBadminton.getId(), i, i)))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.data.resourceTypeCode").value("BADMINTON"))
                    .andExpect(jsonPath("$.data.version").value(0))
                    .andReturn();
            if (i == 1) {
                firstResourceId = objectMapper
                        .readTree(created.getResponse().getContentAsString())
                        .path("data").path("id").asText();
            }
        }

        // Check usage from v_tenant_resource_usage view
        mockMvc.perform(get("/api/v1/owner/resources/usage")
                        .header("Authorization", "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.planCode").value("FREE"))
                .andExpect(jsonPath("$.data.activeResources").value(5))
                .andExpect(jsonPath("$.data.maxResources").value(5))
                .andExpect(jsonPath("$.data.remainingResources").value(0));

        // 4. 6th active resource must be rejected with 403 RESOURCE_LIMIT_EXCEEDED
        mockMvc.perform(post("/api/v1/owner/venues/" + venueAId + "/resources")
                        .header("Authorization", "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceTypeId": "%s",
                                  "name": "Sân 06",
                                  "capacity": 4
                                }
                                """.formatted(systemBadminton.getId())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("RESOURCE_LIMIT_EXCEEDED"));

        // 5. Creating an inactive 6th resource succeeds; reactivating it while 5 are active is rejected
        MvcResult inactiveRes = mockMvc.perform(post("/api/v1/owner/venues/" + venueAId + "/resources")
                        .header("Authorization", "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceTypeId": "%s",
                                  "name": "Phòng 01",
                                  "capacity": 8,
                                  "active": false
                                }
                                """.formatted(systemStudyRoom.getId())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.active").value(false))
                .andReturn();

        String inactiveResourceId = objectMapper
                .readTree(inactiveRes.getResponse().getContentAsString())
                .path("data").path("id").asText();

        mockMvc.perform(put("/api/v1/owner/venues/" + venueAId + "/resources/" + inactiveResourceId)
                        .header("Authorization", "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceTypeId": "%s",
                                  "name": "Phòng 01",
                                  "capacity": 8,
                                  "active": true,
                                  "version": 0
                                }
                                """.formatted(systemStudyRoom.getId())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("RESOURCE_LIMIT_EXCEEDED"));

        // 6. Deactivate first resource -> frees 1 slot -> version increments -> inactive resource can now activate
        mockMvc.perform(put("/api/v1/owner/venues/" + venueAId + "/resources/" + firstResourceId)
                        .header("Authorization", "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceTypeId": "%s",
                                  "name": "Sân 01",
                                  "capacity": 4,
                                  "active": false,
                                  "version": 0
                                }
                                """.formatted(systemBadminton.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.active").value(false))
                .andExpect(jsonPath("$.data.version").value(1));

        mockMvc.perform(put("/api/v1/owner/venues/" + venueAId + "/resources/" + inactiveResourceId)
                        .header("Authorization", "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceTypeId": "%s",
                                  "name": "Phòng 01",
                                  "capacity": 8,
                                  "active": true,
                                  "version": 0
                                }
                                """.formatted(systemStudyRoom.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.active").value(true))
                .andExpect(jsonPath("$.data.version").value(1));

        // 7. Duplicate name in same venue rejected with 409
        mockMvc.perform(post("/api/v1/owner/venues/" + venueAId + "/resources")
                        .header("Authorization", "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceTypeId": "%s",
                                  "name": "sân 02",
                                  "active": false
                                }
                                """.formatted(systemBadminton.getId())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RESOURCE_NAME_ALREADY_EXISTS"));

        // 8. Owner B (different tenant) is strictly isolated from Owner A's venue, resources, and custom type
        String ownerBToken = registerOnboardAndGetOwnerToken("ownerb@other.vn", "Owner B", "Other Club");
        String venueBId = createVenue(ownerBToken, "other-club", "Other Club");

        mockMvc.perform(get("/api/v1/owner/venues/" + venueAId + "/resources")
                        .header("Authorization", "Bearer " + ownerBToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("VENUE_NOT_FOUND"));

        mockMvc.perform(delete("/api/v1/owner/venues/" + venueAId + "/resources/" + firstResourceId)
                        .header("Authorization", "Bearer " + ownerBToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("VENUE_NOT_FOUND"));

        mockMvc.perform(post("/api/v1/owner/venues/" + venueBId + "/resources")
                        .header("Authorization", "Bearer " + ownerBToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceTypeId": "%s",
                                  "name": "Steal Custom Type"
                                }
                                """.formatted(customTypeId)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESOURCE_TYPE_NOT_FOUND"));
    }

    @Test
    void customerRole_cannotAccessResourceEndpoints() throws Exception {
        String customerToken = registerAndLogin("cust-res@example.com", "Customer").accessToken();

        mockMvc.perform(get("/api/v1/owner/resource-types")
                        .header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(get("/api/v1/owner/resources/usage")
                        .header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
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
                                {
                                  "slug": "%s",
                                  "name": "%s",
                                  "address": "123 Đường Chính",
                                  "city": "Hà Nội"
                                }
                                """.formatted(slug, name)))
                .andExpect(status().isCreated())
                .andReturn();

        return objectMapper
                .readTree(res.getResponse().getContentAsString())
                .path("data").path("id").asText();
    }
}
