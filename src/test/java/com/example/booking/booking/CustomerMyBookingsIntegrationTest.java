package com.example.booking.booking;

import com.example.booking.auth.repository.AppUserRepository;
import com.example.booking.auth.repository.EmailOtpRepository;
import com.example.booking.auth.repository.RefreshTokenRepository;
import com.example.booking.booking.entity.Booking;
import com.example.booking.booking.entity.enums.BookingSource;
import com.example.booking.booking.entity.enums.BookingStatus;
import com.example.booking.booking.entity.enums.CancelledBy;
import com.example.booking.booking.repository.BookingEventRepository;
import com.example.booking.booking.repository.BookingRepository;
import com.example.booking.media.repository.VenueImageRepository;
import com.example.booking.notification.repository.EmailOutboxRepository;
import com.example.booking.payment.entity.Payment;
import com.example.booking.payment.entity.enums.PaymentKind;
import com.example.booking.payment.entity.enums.PaymentMethod;
import com.example.booking.payment.entity.enums.PaymentStatus;
import com.example.booking.payment.repository.PaymentRepository;
import com.example.booking.policy.repository.BookingPolicyRepository;
import com.example.booking.pricing.repository.PricingRuleRepository;
import com.example.booking.resource.entity.ResourceType;
import com.example.booking.resource.entity.enums.ResourceCategory;
import com.example.booking.resource.repository.ResourceRepository;
import com.example.booking.resource.repository.ResourceTypeRepository;
import com.example.booking.tenant.repository.TenantRepository;
import com.example.booking.venue.entity.Venue;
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
import java.util.UUID;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CustomerMyBookingsIntegrationTest {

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
    private PaymentRepository paymentRepository;
    @Autowired
    private VenueImageRepository venueImageRepository;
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
        venueImageRepository.deleteAll();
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
    void unauthenticatedRequests_return401() throws Exception {
        mockMvc.perform(get("/api/v1/my/bookings"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/my/bookings/" + UUID.randomUUID()))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/my/bookings/" + UUID.randomUUID() + "/cancel")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Bận\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void myBookings_listDetailCancelIsolationAndPolicyGuards_endToEnd() throws Exception {
        // Owner sets up venue + court + 2-hour freeCancel policy + pricing + cover photo
        String ownerToken = registerOnboardAndGetOwnerToken("owner@mybk.vn", "Chủ Sân", "Arena MyBK");
        LocalDate futureDate = LocalDate.now(VN_ZONE).plusDays(2);
        short openDow = (short) futureDate.getDayOfWeek().getValue();

        String venueId = createVenue(ownerToken, "san-mybk-arena", "Sân Cầu Lông MyBK", openDow);
        String resourceId = createResource(ownerToken, venueId, badmintonType.getId().toString(), "Sân 01");
        createPricingRule(ownerToken, venueId, badmintonType.getId().toString(), 120000);
        configurePolicy(ownerToken, venueId, badmintonType.getId().toString(), 2, 0);
        uploadCoverImage(ownerToken, venueId);

        Venue venue = venueRepository.findById(UUID.fromString(venueId)).orElseThrow();
        UUID resourceUuid = UUID.fromString(resourceId);

        // Two separate customers
        CustomerSession customerA = registerAndLoginCustomer("khach-a@mybk.vn", "Nguyễn Văn A");
        CustomerSession customerB = registerAndLoginCustomer("khach-b@mybk.vn", "Trần Thị B");

        // Customer A creates & confirms a real upcoming booking via public hold+confirm endpoints
        MvcResult holdRes = mockMvc.perform(post("/api/v1/public/bookings/hold")
                        .header("Authorization", "Bearer " + customerA.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceId": "%s",
                                  "date": "%s",
                                  "startTime": "18:00",
                                  "endTime": "19:00",
                                  "participants": 4
                                }
                                """.formatted(resourceId, futureDate)))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode holdData = objectMapper.readTree(holdRes.getResponse().getContentAsString()).path("data");
        String upcomingBookingId = holdData.path("id").asText();
        String upcomingCode = holdData.path("code").asText();
        String holdToken = holdData.path("holdToken").asText();

        mockMvc.perform(post("/api/v1/public/bookings/" + upcomingBookingId + "/confirm")
                        .header("Authorization", "Bearer " + customerA.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "holdToken": "%s",
                                  "guestName": "Nguyễn Văn A",
                                  "guestPhone": "0901234567"
                                }
                                """.formatted(holdToken)))
                .andExpect(status().isOk());

        // Record a real SUCCEEDED deposit payment of 60,000 VND on Customer A's upcoming booking
        Instant now = Instant.now();
        Booking upcomingEntity = bookingRepository.findById(UUID.fromString(upcomingBookingId)).orElseThrow();
        upcomingEntity.setDepositRequired(60000L);
        bookingRepository.saveAndFlush(upcomingEntity);

        paymentRepository.saveAndFlush(Payment.builder()
                .tenantId(venue.getTenantId())
                .bookingId(upcomingEntity.getId())
                .kind(PaymentKind.DEPOSIT)
                .method(PaymentMethod.VIETQR)
                .amount(60000L)
                .status(PaymentStatus.SUCCEEDED)
                .providerTxnRef("PAYOS-MYBK-001")
                .paidAt(now)
                .createdAt(now)
                .build());

        // Add Customer A's past COMPLETED booking
        Booking pastCompleted = bookingRepository.saveAndFlush(Booking.builder()
                .tenantId(venue.getTenantId())
                .venueId(venue.getId())
                .resourceId(resourceUuid)
                .code("DC-PAST0001")
                .status(BookingStatus.COMPLETED)
                .source(BookingSource.ONLINE)
                .customerUserId(customerA.userId())
                .guestName("Nguyễn Văn A")
                .guestEmail("khach-a@mybk.vn")
                .startAt(now.minus(Duration.ofDays(3)))
                .endAt(now.minus(Duration.ofDays(3)).plus(Duration.ofHours(1)))
                .priceTotal(120000L)
                .depositRequired(0L)
                .confirmedAt(now.minus(Duration.ofDays(4)))
                .checkedInAt(now.minus(Duration.ofDays(3)))
                .createdAt(now.minus(Duration.ofDays(4)))
                .build());

        // Add Customer A's expired hold & pre-confirm released hold -> both must be HIDDEN from history
        bookingRepository.saveAndFlush(Booking.builder()
                .tenantId(venue.getTenantId())
                .venueId(venue.getId())
                .resourceId(resourceUuid)
                .code("DC-EXP00001")
                .status(BookingStatus.EXPIRED)
                .source(BookingSource.ONLINE)
                .customerUserId(customerA.userId())
                .startAt(now.plus(Duration.ofDays(5)))
                .endAt(now.plus(Duration.ofDays(5)).plus(Duration.ofHours(1)))
                .holdExpiresAt(now.minus(Duration.ofMinutes(15)))
                .build());

        bookingRepository.saveAndFlush(Booking.builder()
                .tenantId(venue.getTenantId())
                .venueId(venue.getId())
                .resourceId(resourceUuid)
                .code("DC-REL00001")
                .status(BookingStatus.CANCELLED)
                .source(BookingSource.ONLINE)
                .customerUserId(customerA.userId())
                .startAt(now.plus(Duration.ofDays(6)))
                .endAt(now.plus(Duration.ofDays(6)).plus(Duration.ofHours(1)))
                .cancelledAt(now)
                .cancelledBy(CancelledBy.CUSTOMER)
                .cancelReason("Khách hủy giữ chỗ tạm")
                .confirmedAt(null)
                .build());

        // Add Customer A's late-window booking (starts in 30m, inside 2h freeCancelHours -> cannot self-cancel)
        Booking tooLateBooking = bookingRepository.saveAndFlush(Booking.builder()
                .tenantId(venue.getTenantId())
                .venueId(venue.getId())
                .resourceId(resourceUuid)
                .code("DC-LATE0001")
                .status(BookingStatus.CONFIRMED)
                .source(BookingSource.ONLINE)
                .customerUserId(customerA.userId())
                .guestName("Nguyễn Văn A")
                .startAt(now.plus(Duration.ofMinutes(30)))
                .endAt(now.plus(Duration.ofMinutes(90)))
                .priceTotal(120000L)
                .depositRequired(0L)
                .confirmedAt(now.minus(Duration.ofHours(5)))
                .build());

        // Add Customer B's booking (must NEVER appear for Customer A!)
        Booking customerBBooking = bookingRepository.saveAndFlush(Booking.builder()
                .tenantId(venue.getTenantId())
                .venueId(venue.getId())
                .resourceId(resourceUuid)
                .code("DC-CUSTB001")
                .status(BookingStatus.CONFIRMED)
                .source(BookingSource.ONLINE)
                .customerUserId(customerB.userId())
                .guestName("Trần Thị B")
                .startAt(now.plus(Duration.ofDays(4)))
                .endAt(now.plus(Duration.ofDays(4)).plus(Duration.ofHours(1)))
                .priceTotal(120000L)
                .depositRequired(0L)
                .confirmedAt(now)
                .build());

        // 1. Customer A list all -> sees ONLY 3 real bookings (2 upcoming, 1 past, 0 cancelled); excludes EXPIRED, unreleased hold, & Customer B
        mockMvc.perform(get("/api/v1/my/bookings")
                        .header("Authorization", "Bearer " + customerA.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalItems").value(3))
                .andExpect(jsonPath("$.data.counts.all").value(3))
                .andExpect(jsonPath("$.data.counts.upcoming").value(2))
                .andExpect(jsonPath("$.data.counts.past").value(1))
                .andExpect(jsonPath("$.data.counts.cancelled").value(0))
                .andExpect(jsonPath("$.data.items[*].code", contains(tooLateBooking.getCode(), upcomingCode, pastCompleted.getCode())))
                .andExpect(jsonPath("$.data.items[1].netPaid").value(60000))
                .andExpect(jsonPath("$.data.items[1].remainingAmount").value(60000))
                .andExpect(jsonPath("$.data.items[1].paymentStatus").value("DEPOSIT_PAID"))
                .andExpect(jsonPath("$.data.items[1].canCancel").value(true))
                .andExpect(jsonPath("$.data.items[1].venueCoverImageUrl", startsWith("/api/v1/public/images/")))
                .andExpect(jsonPath("$.data.items[0].canCancel").value(false));

        // 2. Search by booking code or unaccented venue name works
        mockMvc.perform(get("/api/v1/my/bookings")
                        .param("q", upcomingCode)
                        .header("Authorization", "Bearer " + customerA.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalItems").value(1))
                .andExpect(jsonPath("$.data.items[0].code").value(upcomingCode));

        // 3. Detail endpoint returns full QR ticket & payment history (without raw providerPayload)
        mockMvc.perform(get("/api/v1/my/bookings/" + upcomingBookingId)
                        .header("Authorization", "Bearer " + customerA.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.booking.code").value(upcomingCode))
                .andExpect(jsonPath("$.data.booking.netPaid").value(60000))
                .andExpect(jsonPath("$.data.booking.paymentStatus").value("DEPOSIT_PAID"))
                .andExpect(jsonPath("$.data.remainingAmount").value(60000))
                .andExpect(jsonPath("$.data.payments.length()").value(1))
                .andExpect(jsonPath("$.data.payments[0].method").value("VIETQR"))
                .andExpect(jsonPath("$.data.payments[0].status").value("SUCCEEDED"));

        // 4. IDOR guard: Customer B cannot view or cancel Customer A's booking
        mockMvc.perform(get("/api/v1/my/bookings/" + upcomingBookingId)
                        .header("Authorization", "Bearer " + customerB.accessToken()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("BOOKING_NOT_FOUND"));

        mockMvc.perform(post("/api/v1/my/bookings/" + upcomingBookingId + "/cancel")
                        .header("Authorization", "Bearer " + customerB.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Hack\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("BOOKING_NOT_FOUND"));

        // Customer B only sees their own 1 booking
        mockMvc.perform(get("/api/v1/my/bookings")
                        .header("Authorization", "Bearer " + customerB.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalItems").value(1))
                .andExpect(jsonPath("$.data.items[0].code").value(customerBBooking.getCode()));

        // 5. Cancellation past freeCancelDeadline -> 400 CANCELLATION_DEADLINE_PASSED
        mockMvc.perform(post("/api/v1/my/bookings/" + tooLateBooking.getId() + "/cancel")
                        .header("Authorization", "Bearer " + customerA.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Trễ giờ\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CANCELLATION_DEADLINE_PASSED"));

        // 6. Customer A cancels eligible upcoming booking -> 200 OK & moves to cancelled tab
        mockMvc.perform(post("/api/v1/my/bookings/" + upcomingBookingId + "/cancel")
                        .header("Authorization", "Bearer " + customerA.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Đổi lịch chơi\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.booking.status").value("CANCELLED"))
                .andExpect(jsonPath("$.data.booking.cancelledBy").value("CUSTOMER"))
                .andExpect(jsonPath("$.data.booking.cancelReason").value("Đổi lịch chơi"));

        // Re-cancel returns 409 BOOKING_ALREADY_CANCELLED
        mockMvc.perform(post("/api/v1/my/bookings/" + upcomingBookingId + "/cancel")
                        .header("Authorization", "Bearer " + customerA.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BOOKING_ALREADY_CANCELLED"));

        // Cancelled tab now contains the cancelled booking
        mockMvc.perform(get("/api/v1/my/bookings")
                        .param("tab", "cancelled")
                        .header("Authorization", "Bearer " + customerA.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.counts.upcoming").value(1))
                .andExpect(jsonPath("$.data.counts.cancelled").value(1))
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].code").value(upcomingCode));

        // 7. Boundary validation on invalid tab & page size
        mockMvc.perform(get("/api/v1/my/bookings")
                        .param("tab", "invalid_tab")
                        .header("Authorization", "Bearer " + customerA.accessToken()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mockMvc.perform(get("/api/v1/my/bookings")
                        .param("size", "100")
                        .header("Authorization", "Bearer " + customerA.accessToken()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    private record CustomerSession(UUID userId, String accessToken) {
    }

    private CustomerSession registerAndLoginCustomer(String email, String fullName) throws Exception {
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
        return new CustomerSession(
                UUID.fromString(data.path("user").path("id").asText()),
                data.path("accessToken").asText()
        );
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

    private String createVenue(String ownerToken, String slug, String name, short dayOfWeek) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/owner/venues")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "slug": "%s",
                                  "name": "%s",
                                  "address": "123 Nguyễn Trãi",
                                  "district": "Thanh Xuân",
                                  "city": "Hà Nội",
                                  "openingHours": [
                                    {"dayOfWeek": %d, "openTime": "06:00", "closeTime": "22:00"}
                                  ]
                                }
                                """.formatted(slug, name, dayOfWeek)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).path("data").path("id").asText();
    }

    private String createResource(String ownerToken, String venueId, String typeId, String name) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/owner/venues/" + venueId + "/resources")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceTypeId": "%s",
                                  "name": "%s",
                                  "capacity": 4,
                                  "active": true
                                }
                                """.formatted(typeId, name)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).path("data").path("id").asText();
    }

    private void createPricingRule(String ownerToken, String venueId, String typeId, long pricePerHour) throws Exception {
        mockMvc.perform(post("/api/v1/owner/venues/" + venueId + "/pricing-rules")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resourceTypeId": "%s",
                                  "name": "Giá tiêu chuẩn",
                                  "daysOfWeek": [1,2,3,4,5,6,7],
                                  "startTime": "06:00",
                                  "endTime": "22:00",
                                  "pricePerHour": %d,
                                  "priority": 0
                                }
                                """.formatted(typeId, pricePerHour)))
                .andExpect(status().isCreated());
    }

    private void configurePolicy(
            String ownerToken,
            String venueId,
            String typeId,
            int freeCancelHours,
            int depositPercent
    ) throws Exception {
        mockMvc.perform(put("/api/v1/owner/venues/" + venueId + "/policies/" + typeId)
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "requireLogin": false,
                                  "holdMinutes": 10,
                                  "minAdvanceMinutes": 0,
                                  "maxAdvanceDays": 30,
                                  "freeCancelHours": %d,
                                  "depositPercent": %d
                                }
                                """.formatted(freeCancelHours, depositPercent)))
                .andExpect(status().isOk());
    }

    private void uploadCoverImage(String ownerToken, String venueId) throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "cover.png", "image/png", MINIMAL_PNG);
        mockMvc.perform(multipart("/api/v1/owner/venues/" + venueId + "/images")
                        .file(file)
                        .param("altText", "Ảnh sân MyBK")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isCreated());
    }
}
