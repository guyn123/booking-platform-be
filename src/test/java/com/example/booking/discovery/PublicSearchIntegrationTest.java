package com.example.booking.discovery;

import com.example.booking.auth.repository.AppUserRepository;
import com.example.booking.auth.repository.EmailOtpRepository;
import com.example.booking.auth.repository.RefreshTokenRepository;
import com.example.booking.booking.entity.Booking;
import com.example.booking.booking.entity.enums.BookingStatus;
import com.example.booking.booking.repository.BookingRepository;
import com.example.booking.media.repository.VenueImageRepository;
import com.example.booking.policy.repository.BookingPolicyRepository;
import com.example.booking.pricing.repository.PricingRuleRepository;
import com.example.booking.resource.entity.ResourceType;
import com.example.booking.resource.entity.enums.ResourceCategory;
import com.example.booking.resource.repository.ResourceRepository;
import com.example.booking.resource.repository.ResourceTypeRepository;
import com.example.booking.tenant.entity.Tenant;
import com.example.booking.tenant.entity.enums.TenantStatus;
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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.*;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PublicSearchIntegrationTest {

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private static final byte[] MINIMAL_PNG = new byte[]{
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
            0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01,
            0x08, 0x06, 0x00, 0x00, 0x00, 0x1F, 0x15, (byte) 0xC4,
            (byte) 0x89, 0x00, 0x00, 0x00, 0x0A, 0x49, 0x44, 0x41,
            0x54, 0x78, (byte) 0x9C, 0x63, 0x00, 0x01, 0x00, 0x00,
            0x05, 0x00, 0x01, 0x0D, 0x0A, 0x2D, (byte) 0xB4, 0x00,
            0x00, 0x00, 0x00, 0x49, 0x45, 0x4E, 0x44, (byte) 0xAE,
            0x42, 0x60, (byte) 0x82
    };

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private VenueImageRepository venueImageRepository;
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
    private ResourceType studyRoomType;
    private LocalDate targetDate;
    private LocalDate closedDate;

    @BeforeEach
    void setUp() {
        cleanAll();
        targetDate = LocalDate.now(VN_ZONE).plusDays(2);
        closedDate = targetDate.plusDays(1);

        badmintonType = resourceTypeRepository.save(ResourceType.builder()
                .tenantId(null)
                .code("BADMINTON")
                .name("Cầu lông")
                .category(ResourceCategory.THE_THAO)
                .icon("badminton")
                .slotMinutes((short) 60)
                .sortOrder(1)
                .attributeSchema(List.of(
                        Map.of("key", "surface", "label", "Mặt sân", "type", "select",
                                "options", List.of("Thảm PVC", "Gỗ", "Xi măng")),
                        Map.of("key", "indoor", "label", "Trong nhà", "type", "boolean")
                ))
                .filterSchema(List.of(
                        Map.of("key", "surface", "label", "Mặt sân", "type", "select", "source", "attributes"),
                        Map.of("key", "indoor", "label", "Trong nhà", "type", "boolean", "source", "attributes")
                ))
                .active(true)
                .build());

        studyRoomType = resourceTypeRepository.save(ResourceType.builder()
                .tenantId(null)
                .code("STUDY_ROOM")
                .name("Phòng học nhóm")
                .category(ResourceCategory.HOC_TAP)
                .icon("book")
                .slotMinutes((short) 60)
                .sortOrder(2)
                .attributeSchema(List.of(
                        Map.of("key", "projector", "label", "Máy chiếu", "type", "boolean"),
                        Map.of("key", "whiteboard", "label", "Bảng trắng", "type", "boolean")
                ))
                .filterSchema(List.of(
                        Map.of("key", "capacity", "label", "Sức chứa tối thiểu", "type", "number_min", "source", "column"),
                        Map.of("key", "projector", "label", "Có máy chiếu", "type", "boolean", "source", "attributes")
                ))
                .active(true)
                .build());
    }

    @AfterEach
    void tearDown() {
        cleanAll();
    }

    private void cleanAll() {
        venueImageRepository.deleteAll();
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
    void searchFiltersAndVenues_supportsLocationCategoryDynamicFilterSchemaAvailabilityAndSorting() throws Exception {
        short openDow = (short) targetDate.getDayOfWeek().getValue();

        // Tenant 1: Badminton in TP. Hồ Chí Minh / Quận 7 (with cover image, PVC + indoor court, open 16:00-21:00)
        String token1 = registerOnboardAndGetOwnerToken("owner1@search.vn", "Owner 1", "Sport Hub HCM");
        String badmintonVenueId = createVenue(token1, "san-cau-long-q7", "Sân Cầu Lông Quận 7",
                "123 Nguyễn Thị Thập", "Quận 7", "TP. Hồ Chí Minh", openDow, "16:00", "21:00");
        String badmintonCourt1Id = createResource(token1, badmintonVenueId, badmintonType.getId().toString(),
                "Sân 01 PVC", 4, "{\"surface\":\"Thảm PVC\",\"indoor\":true}");
        createPricingRule(token1, badmintonVenueId, badmintonType.getId().toString(), "Giờ chiều tối", 120000);
        uploadVenueCoverImage(token1, badmintonVenueId, "Toàn cảnh sân cầu lông Q7");

        // Book 18:00-20:00 on badmintonCourt1Id so 18:00-20:00 is FULL while 16:00-18:00 & 20:00-21:00 remain AVAILABLE
        Venue badmintonVenue = venueRepository.findById(UUID.fromString(badmintonVenueId)).orElseThrow();
        bookingRepository.save(Booking.builder()
                .tenantId(badmintonVenue.getTenantId())
                .venueId(badmintonVenue.getId())
                .resourceId(UUID.fromString(badmintonCourt1Id))
                .code("BK-S-FULL")
                .status(BookingStatus.CONFIRMED)
                .startAt(ZonedDateTime.of(targetDate, LocalTime.of(18, 0), VN_ZONE).toInstant())
                .endAt(ZonedDateTime.of(targetDate, LocalTime.of(20, 0), VN_ZONE).toInstant())
                .confirmedAt(Instant.now())
                .build());

        // Tenant 2: Study Hub in TP. Ho Chi Minh (no accents -> tests normalization!) / Thủ Đức
        // Has Room A (capacity 10, projector=true, 90k/h) and Room B (capacity 4, projector=false)
        String token2 = registerOnboardAndGetOwnerToken("owner2@search.vn", "Owner 2", "Study Hub HCM");
        String studyVenueId = createVenue(token2, "phong-hoc-thu-duc", "Thư Viện Học Nhóm Thủ Đức",
                "88 Võ Văn Ngân", "Thủ Đức", "TP. Ho Chi Minh", openDow, "08:00", "21:00");
        createResource(token2, studyVenueId, studyRoomType.getId().toString(),
                "Phòng Nhóm Lớn", 10, "{\"projector\":true,\"whiteboard\":true}");
        createResource(token2, studyVenueId, studyRoomType.getId().toString(),
                "Phòng Nhỏ", 4, "{\"projector\":false,\"whiteboard\":true}");
        createPricingRule(token2, studyVenueId, studyRoomType.getId().toString(), "Giá tiêu chuẩn", 90000);

        // Tenant 3: Badminton in Hà Nội / Thanh Xuân (wood floor, outdoor, split attributes across 2 courts to test conjunctive filter!)
        String token3 = registerOnboardAndGetOwnerToken("owner3@search.vn", "Owner 3", "HN Badminton");
        String hnVenueId = createVenue(token3, "san-ha-noi-go", "Sân Cầu Lông Thanh Xuân",
                "124 Nguyễn Trãi", "Thanh Xuân", "Hà Nội", openDow, "16:00", "21:00");
        createResource(token3, hnVenueId, badmintonType.getId().toString(),
                "Sân Gỗ Trong Nhà", 4, "{\"surface\":\"Gỗ\",\"indoor\":true}");
        createResource(token3, hnVenueId, badmintonType.getId().toString(),
                "Sân PVC Ngoài Trời", 4, "{\"surface\":\"Thảm PVC\",\"indoor\":false}");
        createPricingRule(token3, hnVenueId, badmintonType.getId().toString(), "Giá HN", 150000);

        // Hidden venue under Tenant 3 -> must NOT appear in search or filter counts
        String hiddenVenueId = createVenue(token3, "san-an-bao-tri", "Sân Ẩn Bảo Trì",
                "10 Lê Văn Lương", "Cầu Giấy", "Hà Nội", openDow, "08:00", "20:00");
        Venue hiddenVenue = venueRepository.findById(UUID.fromString(hiddenVenueId)).orElseThrow();
        hiddenVenue.setStatus(VenueStatus.HIDDEN);
        venueRepository.save(hiddenVenue);

        // Suspended tenant venue -> must NOT appear in search or filter counts
        String token4 = registerOnboardAndGetOwnerToken("owner4@search.vn", "Owner 4", "Suspended Org");
        String suspendedVenueId = createVenue(token4, "san-bi-khoa", "Sân Bị Khóa",
                "1 Lê Lợi", "Quận 1", "Đà Nẵng", openDow, "08:00", "20:00");
        Venue suspendedVenue = venueRepository.findById(UUID.fromString(suspendedVenueId)).orElseThrow();
        Tenant suspendedTenant = tenantRepository.findById(suspendedVenue.getTenantId()).orElseThrow();
        suspendedTenant.setStatus(TenantStatus.SUSPENDED);
        tenantRepository.save(suspendedTenant);

        // 1. Filters metadata merges "TP. Hồ Chí Minh" + "TP. Ho Chi Minh" into 1 accented city with 2 venues,
        // excludes Đà Nẵng (suspended) & Cầu Giấy (hidden), and enriches filter_schema options from attribute_schema!
        mockMvc.perform(get("/api/v1/public/search/filters"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.cities.length()").value(2))
                .andExpect(jsonPath("$.data.cities[0].city").value("TP. Hồ Chí Minh"))
                .andExpect(jsonPath("$.data.cities[0].venueCount").value(2))
                .andExpect(jsonPath("$.data.cities[0].districts", containsInAnyOrder("Quận 7", "Thủ Đức")))
                .andExpect(jsonPath("$.data.cities[1].city").value("Hà Nội"))
                .andExpect(jsonPath("$.data.cities[1].venueCount").value(1))
                .andExpect(jsonPath("$.data.cities[1].districts", contains("Thanh Xuân")))
                .andExpect(jsonPath("$.data.resourceTypes[0].code").value("BADMINTON"))
                .andExpect(jsonPath("$.data.resourceTypes[0].venueCount").value(2))
                .andExpect(jsonPath("$.data.resourceTypes[0].filters[0].key").value("surface"))
                .andExpect(jsonPath("$.data.resourceTypes[0].filters[0].options",
                        contains("Thảm PVC", "Gỗ", "Xi măng")))
                .andExpect(jsonPath("$.data.resourceTypes[1].code").value("STUDY_ROOM"))
                .andExpect(jsonPath("$.data.resourceTypes[1].filters[0].key").value("capacity"))
                .andExpect(jsonPath("$.data.resourceTypes[1].filters[0].source").value("column"));

        // 2. Default public search returns 3 active venues (no sensitive fields) + coverImageUrl on badmintonVenue
        mockMvc.perform(get("/api/v1/public/search")
                        .param("date", targetDate.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalItems").value(3))
                .andExpect(jsonPath("$.data.items[*].slug",
                        containsInAnyOrder("san-cau-long-q7", "phong-hoc-thu-duc", "san-ha-noi-go")))
                .andExpect(jsonPath("$.data.items[0].tenantId").doesNotExist())
                .andExpect(jsonPath("$.data.items[0].bankAccountNo").doesNotExist())
                .andExpect(jsonPath("$.data.items[?(@.slug=='san-cau-long-q7')].coverImageUrl",
                        everyItem(startsWith("/api/v1/public/images/"))))
                .andExpect(jsonPath("$.data.items[?(@.slug=='san-cau-long-q7')].imageCount", contains(1)))
                .andExpect(jsonPath("$.data.items[?(@.slug=='san-cau-long-q7')].availableSlotCount", contains(3)))
                .andExpect(jsonPath("$.data.items[?(@.slug=='san-cau-long-q7')].quickSlots",
                        contains(contains("16:00", "17:00", "20:00"))));

        // 3. Accent-insensitive city filter matches BOTH TP. Hồ Chí Minh and TP. Ho Chi Minh
        mockMvc.perform(get("/api/v1/public/search")
                        .param("city", "TP. Hồ Chí Minh")
                        .param("date", targetDate.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalItems").value(2))
                .andExpect(jsonPath("$.data.items[*].slug",
                        containsInAnyOrder("san-cau-long-q7", "phong-hoc-thu-duc")));

        // 4. Category filter HOC_TAP + dynamic column filter f_capacity=8 + f_projector=true
        mockMvc.perform(get("/api/v1/public/search")
                        .param("category", "HOC_TAP")
                        .param("f_capacity", "8")
                        .param("f_projector", "true")
                        .param("date", targetDate.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalItems").value(1))
                .andExpect(jsonPath("$.data.items[0].slug").value("phong-hoc-thu-duc"))
                .andExpect(jsonPath("$.data.items[0].matchedResourceCount").value(1));

        // 5. Conjunctive dynamic filter: f_surface=Tham PVC + f_indoor=true MUST match ONLY Q7
        // (HN has Wood+Indoor on court 1 and PVC+Outdoor on court 2, never BOTH on the same court!)
        mockMvc.perform(get("/api/v1/public/search")
                        .param("resourceTypeCode", "BADMINTON")
                        .param("f_surface", "Tham PVC")
                        .param("f_indoor", "true")
                        .param("date", targetDate.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalItems").value(1))
                .andExpect(jsonPath("$.data.items[0].slug").value("san-cau-long-q7"));

        // 6. Time window filter 18:00-20:00 excludes Q7 (booked 18-20) and keeps HN & Study Hub
        mockMvc.perform(get("/api/v1/public/search")
                        .param("date", targetDate.toString())
                        .param("startTime", "18:00")
                        .param("endTime", "20:00"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalItems").value(2))
                .andExpect(jsonPath("$.data.items[*].slug",
                        containsInAnyOrder("phong-hoc-thu-duc", "san-ha-noi-go")));

        // 7. Closed date with onlyAvailable=true returns 0 items; without onlyAvailable returns openOnDate=false
        mockMvc.perform(get("/api/v1/public/search")
                        .param("date", closedDate.toString())
                        .param("onlyAvailable", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalItems").value(0));

        mockMvc.perform(get("/api/v1/public/search")
                        .param("date", closedDate.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalItems").value(3))
                .andExpect(jsonPath("$.data.items[0].openOnDate").value(false))
                .andExpect(jsonPath("$.data.items[0].availableSlotCount").value(0));

        // 8. Keyword search matches unaccented Vietnamese address & venue name
        mockMvc.perform(get("/api/v1/public/search")
                        .param("q", "nguyen trai")
                        .param("date", targetDate.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalItems").value(1))
                .andExpect(jsonPath("$.data.items[0].slug").value("san-ha-noi-go"));

        // 9. Sorting price_asc & pagination
        mockMvc.perform(get("/api/v1/public/search")
                        .param("date", targetDate.toString())
                        .param("sort", "price_asc")
                        .param("page", "0")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalItems").value(3))
                .andExpect(jsonPath("$.data.totalPages").value(2))
                .andExpect(jsonPath("$.data.items.length()").value(2))
                .andExpect(jsonPath("$.data.items[0].slug").value("phong-hoc-thu-duc"))
                .andExpect(jsonPath("$.data.items[1].slug").value("san-cau-long-q7"));

        mockMvc.perform(get("/api/v1/public/search")
                        .param("date", targetDate.toString())
                        .param("sort", "price_desc")
                        .param("page", "0")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].slug").value("san-ha-noi-go"));
    }

    @Test
    void searchVenues_rejectsInvalidBoundaryParamsWith400() throws Exception {
        mockMvc.perform(get("/api/v1/public/search")
                        .param("startTime", "20:00")
                        .param("endTime", "18:00"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mockMvc.perform(get("/api/v1/public/search")
                        .param("sort", "unknown_sort"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mockMvc.perform(get("/api/v1/public/search")
                        .param("size", "100"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mockMvc.perform(get("/api/v1/public/search")
                        .param("f_capacity", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mockMvc.perform(get("/api/v1/public/search")
                        .param("date", "not-a-date"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void searchFiltersAndSearch_supportTwoTierVietnamAddressWithoutDistrict() throws Exception {
        String ownerToken = registerOnboardAndGetOwnerToken(
                "two-tier-owner@example.com", "Chủ Sân 2 Cấp", "TwoTier Sports");

        mockMvc.perform(post("/api/v1/owner/venues")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "slug": "san-ba-dinh-2-cap",
                                  "name": "Sân Cầu Lông Ba Đình 2 Cấp",
                                  "address": "Số 78 Hoàng Hoa Thám",
                                  "ward": "Phường Ba Đình",
                                  "city": "Thành phố Hà Nội",
                                  "openingHours": [
                                    {"dayOfWeek": %d, "openTime": "06:00", "closeTime": "22:00"}
                                  ]
                                }
                                """.formatted((short) targetDate.getDayOfWeek().getValue())))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/v1/public/search/filters"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.cities[?(@.city == 'Thành phố Hà Nội')].districts[*]",
                        hasItem("Phường Ba Đình")));

        mockMvc.perform(get("/api/v1/public/search")
                        .param("city", "ha noi")
                        .param("district", "ba dinh")
                        .param("date", targetDate.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].slug").value("san-ba-dinh-2-cap"))
                .andExpect(jsonPath("$.data.items[0].ward").value("Phường Ba Đình"))
                .andExpect(jsonPath("$.data.items[0].district").value(nullValue()));
    }

    private String registerOnboardAndGetOwnerToken(String email, String fullName, String tenantName) throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "Password123", "fullName": "%s"}
                                """.formatted(email, fullName)))
                .andExpect(status().isCreated());

        MvcResult loginRes = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "Password123"}
                                """.formatted(email)))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode data = objectMapper.readTree(loginRes.getResponse().getContentAsString()).path("data");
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

        return objectMapper.readTree(refreshRes.getResponse().getContentAsString())
                .path("data").path("accessToken").asText();
    }

    private String createVenue(
            String ownerToken,
            String slug,
            String name,
            String address,
            String district,
            String city,
            short dayOfWeek,
            String openTime,
            String closeTime
    ) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/owner/venues")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "slug": "%s",
                                  "name": "%s",
                                  "address": "%s",
                                  "district": "%s",
                                  "city": "%s",
                                  "openingHours": [
                                    {"dayOfWeek": %d, "openTime": "%s", "closeTime": "%s"}
                                  ]
                                }
                                """.formatted(slug, name, address, district, city, dayOfWeek, openTime, closeTime)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).path("data").path("id").asText();
    }

    private String createResource(
            String ownerToken,
            String venueId,
            String typeId,
            String name,
            int capacity,
            String attributesJson
    ) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/owner/venues/" + venueId + "/resources")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceTypeId": "%s",
                                  "name": "%s",
                                  "capacity": %d,
                                  "attributes": %s,
                                  "active": true
                                }
                                """.formatted(typeId, name, capacity, attributesJson)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).path("data").path("id").asText();
    }

    private void createPricingRule(
            String ownerToken,
            String venueId,
            String typeId,
            String name,
            long pricePerHour
    ) throws Exception {
        mockMvc.perform(post("/api/v1/owner/venues/" + venueId + "/pricing-rules")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceTypeId": "%s",
                                  "name": "%s",
                                  "daysOfWeek": [1,2,3,4,5,6,7],
                                  "startTime": "06:00",
                                  "endTime": "23:00",
                                  "pricePerHour": %d,
                                  "priority": 0
                                }
                                """.formatted(typeId, name, pricePerHour)))
                .andExpect(status().isCreated());
    }

    private void uploadVenueCoverImage(String ownerToken, String venueId, String altText) throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "cover.png", "image/png", MINIMAL_PNG);
        mockMvc.perform(multipart("/api/v1/owner/venues/" + venueId + "/images")
                        .file(file)
                        .param("altText", altText)
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isCreated());
    }
}
