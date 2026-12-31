package com.example.booking.report;

import com.example.booking.auth.repository.AppUserRepository;
import com.example.booking.auth.repository.EmailOtpRepository;
import com.example.booking.auth.repository.RefreshTokenRepository;
import com.example.booking.booking.entity.Booking;
import com.example.booking.booking.entity.enums.BookingSource;
import com.example.booking.booking.entity.enums.BookingStatus;
import com.example.booking.booking.entity.enums.CancelledBy;
import com.example.booking.booking.repository.BookingEventRepository;
import com.example.booking.booking.repository.BookingRepository;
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
import com.example.booking.staff.repository.StaffInvitationRepository;
import com.example.booking.tenant.entity.Plan;
import com.example.booking.tenant.entity.Tenant;
import com.example.booking.tenant.repository.PlanRepository;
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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.*;
import java.util.UUID;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OwnerReportIntegrationTest {

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private PaymentRepository paymentRepository;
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
    private StaffInvitationRepository staffInvitationRepository;
    @Autowired
    private EmailOutboxRepository emailOutboxRepository;
    @Autowired
    private RefreshTokenRepository refreshTokenRepository;
    @Autowired
    private EmailOtpRepository emailOtpRepository;
    @Autowired
    private AppUserRepository appUserRepository;
    @Autowired
    private TenantRepository tenantRepository;
    @Autowired
    private PlanRepository planRepository;

    private ResourceType badmintonType;

    @BeforeEach
    void setUp() {
        cleanAll();
        planRepository.save(Plan.defaultFreePlan());
        planRepository.save(Plan.builder()
                .code("PRO")
                .name("Chuyên nghiệp")
                .maxResources(20)
                .hasReports(true)
                .priceVndPerMonth(299_000L)
                .active(true)
                .build());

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
        bookingEventRepository.deleteAll();
        bookingRepository.deleteAll();
        pricingRuleRepository.deleteAll();
        bookingPolicyRepository.deleteAll();
        resourceRepository.deleteAll();
        resourceTypeRepository.deleteAll();
        venueOpeningHoursRepository.deleteAll();
        venueRepository.deleteAll();
        staffInvitationRepository.deleteAll();
        emailOutboxRepository.deleteAll();
        refreshTokenRepository.deleteAll();
        emailOtpRepository.deleteAll();
        appUserRepository.deleteAll();
        tenantRepository.deleteAll();
        planRepository.deleteAll();
    }

    @Test
    void reports_enforceAuthRbacPlanGateRevenueOccupancyAndTenantIsolation() throws Exception {
        // 1. Unauthenticated -> 401
        mockMvc.perform(get("/api/v1/owner/reports/plans"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/owner/reports/overview"))
                .andExpect(status().isUnauthorized());

        // Customer -> 403
        String customerToken = registerAndLogin("cust@report.vn", "Khách Report");
        mockMvc.perform(get("/api/v1/owner/reports/plans")
                        .header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/owner/reports/overview")
                        .header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isForbidden());

        // Owner A starts on FREE plan (has_reports = false)
        String ownerAToken = registerOnboardAndGetOwnerToken("owner-a@report.vn", "Owner A", "Arena A");
        LocalDate day1 = LocalDate.of(2026, 12, 14); // Monday
        LocalDate day2 = LocalDate.of(2026, 12, 15); // Tuesday

        String venueAId = createVenue(ownerAToken, "arena-report-a", "Arena Report A");
        String court1Id = createResource(ownerAToken, venueAId, badmintonType.getId().toString(), "Sân 01");
        String court2Id = createResource(ownerAToken, venueAId, badmintonType.getId().toString(), "Sân 02");

        // Invite Staff under Owner A -> Staff must receive 403 on reports!
        MvcResult inviteRes = mockMvc.perform(post("/api/v1/owner/staff/invitations")
                        .header("Authorization", "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"staff@report.vn\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        String inviteToken = objectMapper.readTree(inviteRes.getResponse().getContentAsString())
                .path("data").path("inviteToken").asText();

        MvcResult acceptRes = mockMvc.perform(post("/api/v1/public/staff-invitations/" + inviteToken + "/accept")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Nhân Viên Report\",\"password\":\"Password123\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String staffToken = objectMapper.readTree(acceptRes.getResponse().getContentAsString())
                .path("data").path("accessToken").asText();

        mockMvc.perform(get("/api/v1/owner/reports/plans")
                        .header("Authorization", "Bearer " + staffToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/owner/reports/overview")
                        .header("Authorization", "Bearer " + staffToken))
                .andExpect(status().isForbidden());

        // 2. FREE plan: /plans works & shows hasReports=false, /overview blocked with 403 REPORTS_NOT_INCLUDED_IN_PLAN
        mockMvc.perform(get("/api/v1/owner/reports/plans")
                        .header("Authorization", "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.currentPlan.code").value("FREE"))
                .andExpect(jsonPath("$.data.currentPlan.hasReports").value(false))
                .andExpect(jsonPath("$.data.usage.hasReports").value(false))
                .andExpect(jsonPath("$.data.usage.activeResources").value(2))
                .andExpect(jsonPath("$.data.availablePlans.length()").value(2))
                .andExpect(jsonPath("$.data.availablePlans[*].code", contains("FREE", "PRO")));

        mockMvc.perform(get("/api/v1/owner/reports/overview")
                        .param("from", day1.toString())
                        .param("to", day2.toString())
                        .header("Authorization", "Bearer " + ownerAToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("REPORTS_NOT_INCLUDED_IN_PLAN"));

        // 3. Upgrade Owner A's Tenant to PRO (has_reports = true)
        Venue venueA = venueRepository.findById(UUID.fromString(venueAId)).orElseThrow();
        Tenant tenantA = tenantRepository.findById(venueA.getTenantId()).orElseThrow();
        tenantA.setPlanCode("PRO");
        tenantRepository.saveAndFlush(tenantA);

        // Seed exact deterministic bookings & payments across day1 & day2 (open 08:00-12:00 = 240 min/day × 2 courts × 2 days = 960 min)
        UUID court1Uuid = UUID.fromString(court1Id);
        UUID court2Uuid = UUID.fromString(court2Id);
        Instant now = Instant.now();

        // Booking 1: ONLINE, COMPLETED, Sân 01, day1 08:00-10:00 (120m), 200k, VIETQR paid 200k
        Booking b1 = bookingRepository.saveAndFlush(Booking.builder()
                .tenantId(tenantA.getId())
                .venueId(venueA.getId())
                .resourceId(court1Uuid)
                .code("DC-RPT00001")
                .status(BookingStatus.COMPLETED)
                .source(BookingSource.ONLINE)
                .startAt(ZonedDateTime.of(day1, LocalTime.of(8, 0), VN_ZONE).toInstant())
                .endAt(ZonedDateTime.of(day1, LocalTime.of(10, 0), VN_ZONE).toInstant())
                .priceTotal(200_000L)
                .depositRequired(60_000L)
                .confirmedAt(now)
                .checkedInAt(now)
                .build());
        paymentRepository.saveAndFlush(Payment.builder()
                .tenantId(tenantA.getId())
                .bookingId(b1.getId())
                .kind(PaymentKind.FULL)
                .method(PaymentMethod.VIETQR)
                .amount(200_000L)
                .status(PaymentStatus.SUCCEEDED)
                .providerTxnRef("RPT-VQR-1")
                .paidAt(now)
                .build());

        // Booking 2: STAFF, CONFIRMED, Sân 02, day1 10:00-11:00 (60m), 100k, CASH paid 50k (50k outstanding)
        Booking b2 = bookingRepository.saveAndFlush(Booking.builder()
                .tenantId(tenantA.getId())
                .venueId(venueA.getId())
                .resourceId(court2Uuid)
                .code("DC-RPT00002")
                .status(BookingStatus.CONFIRMED)
                .source(BookingSource.STAFF)
                .startAt(ZonedDateTime.of(day1, LocalTime.of(10, 0), VN_ZONE).toInstant())
                .endAt(ZonedDateTime.of(day1, LocalTime.of(11, 0), VN_ZONE).toInstant())
                .priceTotal(100_000L)
                .depositRequired(0L)
                .confirmedAt(now)
                .build());
        paymentRepository.saveAndFlush(Payment.builder()
                .tenantId(tenantA.getId())
                .bookingId(b2.getId())
                .kind(PaymentKind.DEPOSIT)
                .method(PaymentMethod.CASH)
                .amount(50_000L)
                .status(PaymentStatus.SUCCEEDED)
                .paidAt(now)
                .build());

        // Booking 3: ONLINE, NO_SHOW, Sân 01, day2 10:00-11:00 (60m), 100k, VIETQR deposit 30k kept
        Booking b3 = bookingRepository.saveAndFlush(Booking.builder()
                .tenantId(tenantA.getId())
                .venueId(venueA.getId())
                .resourceId(court1Uuid)
                .code("DC-RPT00003")
                .status(BookingStatus.NO_SHOW)
                .source(BookingSource.ONLINE)
                .startAt(ZonedDateTime.of(day2, LocalTime.of(10, 0), VN_ZONE).toInstant())
                .endAt(ZonedDateTime.of(day2, LocalTime.of(11, 0), VN_ZONE).toInstant())
                .priceTotal(100_000L)
                .depositRequired(30_000L)
                .confirmedAt(now)
                .build());
        paymentRepository.saveAndFlush(Payment.builder()
                .tenantId(tenantA.getId())
                .bookingId(b3.getId())
                .kind(PaymentKind.DEPOSIT)
                .method(PaymentMethod.VIETQR)
                .amount(30_000L)
                .status(PaymentStatus.SUCCEEDED)
                .providerTxnRef("RPT-VQR-3")
                .paidAt(now)
                .build());

        // Booking 4: ONLINE, CANCELLED (after confirm), Sân 02, day2 08:00-09:00, paid 30k then refunded 30k (net 0)
        Booking b4 = bookingRepository.saveAndFlush(Booking.builder()
                .tenantId(tenantA.getId())
                .venueId(venueA.getId())
                .resourceId(court2Uuid)
                .code("DC-RPT00004")
                .status(BookingStatus.CANCELLED)
                .source(BookingSource.ONLINE)
                .startAt(ZonedDateTime.of(day2, LocalTime.of(8, 0), VN_ZONE).toInstant())
                .endAt(ZonedDateTime.of(day2, LocalTime.of(9, 0), VN_ZONE).toInstant())
                .priceTotal(100_000L)
                .depositRequired(30_000L)
                .confirmedAt(now)
                .cancelledAt(now)
                .cancelledBy(CancelledBy.CUSTOMER)
                .build());
        paymentRepository.saveAndFlush(Payment.builder()
                .tenantId(tenantA.getId())
                .bookingId(b4.getId())
                .kind(PaymentKind.DEPOSIT)
                .method(PaymentMethod.VIETQR)
                .amount(30_000L)
                .status(PaymentStatus.SUCCEEDED)
                .providerTxnRef("RPT-VQR-4")
                .paidAt(now)
                .build());
        paymentRepository.saveAndFlush(Payment.builder()
                .tenantId(tenantA.getId())
                .bookingId(b4.getId())
                .kind(PaymentKind.REFUND)
                .method(PaymentMethod.VIETQR)
                .amount(30_000L)
                .status(PaymentStatus.SUCCEEDED)
                .providerTxnRef("RPT-VQR-4-REF")
                .paidAt(now)
                .build());

        // Noise bookings that MUST be excluded (EXPIRED & pre-confirm released hold)
        bookingRepository.saveAndFlush(Booking.builder()
                .tenantId(tenantA.getId())
                .venueId(venueA.getId())
                .resourceId(court2Uuid)
                .code("DC-RPT-EXP")
                .status(BookingStatus.EXPIRED)
                .source(BookingSource.ONLINE)
                .startAt(ZonedDateTime.of(day2, LocalTime.of(9, 0), VN_ZONE).toInstant())
                .endAt(ZonedDateTime.of(day2, LocalTime.of(10, 0), VN_ZONE).toInstant())
                .priceTotal(100_000L)
                .build());
        bookingRepository.saveAndFlush(Booking.builder()
                .tenantId(tenantA.getId())
                .venueId(venueA.getId())
                .resourceId(court2Uuid)
                .code("DC-RPT-REL")
                .status(BookingStatus.CANCELLED)
                .source(BookingSource.ONLINE)
                .startAt(ZonedDateTime.of(day2, LocalTime.of(11, 0), VN_ZONE).toInstant())
                .endAt(ZonedDateTime.of(day2, LocalTime.of(12, 0), VN_ZONE).toInstant())
                .priceTotal(100_000L)
                .confirmedAt(null)
                .cancelledAt(now)
                .build());

        // 4. Verify exact KPI, method breakdown, daily series & resource breakdown
        mockMvc.perform(get("/api/v1/owner/reports/overview")
                        .param("from", day1.toString())
                        .param("to", day2.toString())
                        .param("venueId", venueAId)
                        .header("Authorization", "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.usage.planCode").value("PRO"))
                .andExpect(jsonPath("$.data.usage.hasReports").value(true))
                .andExpect(jsonPath("$.data.summary.totalBookings").value(4))
                .andExpect(jsonPath("$.data.summary.confirmedCount").value(1))
                .andExpect(jsonPath("$.data.summary.completedCount").value(1))
                .andExpect(jsonPath("$.data.summary.noShowCount").value(1))
                .andExpect(jsonPath("$.data.summary.cancelledCount").value(1))
                .andExpect(jsonPath("$.data.summary.onlineBookings").value(3))
                .andExpect(jsonPath("$.data.summary.staffBookings").value(1))
                .andExpect(jsonPath("$.data.summary.cancellationRatePercent").value(25.0))
                .andExpect(jsonPath("$.data.summary.noShowRatePercent").value(25.0))
                .andExpect(jsonPath("$.data.summary.grossBookingValue").value(400000))
                .andExpect(jsonPath("$.data.summary.netRevenueCollected").value(280000))
                .andExpect(jsonPath("$.data.summary.outstandingBalance").value(50000))
                .andExpect(jsonPath("$.data.summary.refundedAmount").value(30000))
                .andExpect(jsonPath("$.data.summary.totalBookedMinutes").value(240))
                .andExpect(jsonPath("$.data.summary.totalAvailableMinutes").value(960))
                .andExpect(jsonPath("$.data.summary.occupancyRatePercent").value(25.0))
                .andExpect(jsonPath("$.data.revenueByMethod[0].method").value("VIETQR"))
                .andExpect(jsonPath("$.data.revenueByMethod[0].netAmount").value(230000))
                .andExpect(jsonPath("$.data.revenueByMethod[1].method").value("CASH"))
                .andExpect(jsonPath("$.data.revenueByMethod[1].netAmount").value(50000))
                .andExpect(jsonPath("$.data.dailySeries.length()").value(2))
                .andExpect(jsonPath("$.data.dailySeries[0].date").value(day1.toString()))
                .andExpect(jsonPath("$.data.dailySeries[0].netRevenueCollected").value(250000))
                .andExpect(jsonPath("$.data.dailySeries[0].occupancyRatePercent").value(37.5))
                .andExpect(jsonPath("$.data.dailySeries[1].date").value(day2.toString()))
                .andExpect(jsonPath("$.data.dailySeries[1].netRevenueCollected").value(30000))
                .andExpect(jsonPath("$.data.dailySeries[1].occupancyRatePercent").value(12.5))
                .andExpect(jsonPath("$.data.resourceBreakdown.length()").value(2))
                .andExpect(jsonPath("$.data.resourceBreakdown[0].resourceName").value("Sân 01"))
                .andExpect(jsonPath("$.data.resourceBreakdown[0].netRevenueCollected").value(230000))
                .andExpect(jsonPath("$.data.resourceBreakdown[0].occupancyRatePercent").value(37.5))
                .andExpect(jsonPath("$.data.resourceBreakdown[1].resourceName").value("Sân 02"))
                .andExpect(jsonPath("$.data.resourceBreakdown[1].netRevenueCollected").value(50000))
                .andExpect(jsonPath("$.data.resourceBreakdown[1].occupancyRatePercent").value(12.5));

        // 5. Cross-tenant isolation: Owner A requesting Owner B's venueId -> 404 VENUE_NOT_FOUND
        String ownerBToken = registerOnboardAndGetOwnerToken("owner-b@report.vn", "Owner B", "Arena B");
        String venueBId = createVenue(ownerBToken, "arena-report-b", "Arena Report B");

        mockMvc.perform(get("/api/v1/owner/reports/overview")
                        .param("from", day1.toString())
                        .param("to", day2.toString())
                        .param("venueId", venueBId)
                        .header("Authorization", "Bearer " + ownerAToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("VENUE_NOT_FOUND"));

        // 6. Boundary date validation -> 400 VALIDATION_ERROR
        mockMvc.perform(get("/api/v1/owner/reports/overview")
                        .param("from", day2.toString())
                        .param("to", day1.toString())
                        .header("Authorization", "Bearer " + ownerAToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mockMvc.perform(get("/api/v1/owner/reports/overview")
                        .param("from", "2025-01-01")
                        .param("to", "2026-12-31")
                        .header("Authorization", "Bearer " + ownerAToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    private String registerAndLogin(String email, String fullName) throws Exception {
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
        return objectMapper.readTree(loginRes.getResponse().getContentAsString())
                .path("data").path("accessToken").asText();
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

    private String createVenue(String ownerToken, String slug, String name) throws Exception {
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
                                    {"dayOfWeek": 1, "openTime": "08:00", "closeTime": "12:00"},
                                    {"dayOfWeek": 2, "openTime": "08:00", "closeTime": "12:00"},
                                    {"dayOfWeek": 3, "openTime": "08:00", "closeTime": "12:00"},
                                    {"dayOfWeek": 4, "openTime": "08:00", "closeTime": "12:00"},
                                    {"dayOfWeek": 5, "openTime": "08:00", "closeTime": "12:00"},
                                    {"dayOfWeek": 6, "openTime": "08:00", "closeTime": "12:00"},
                                    {"dayOfWeek": 7, "openTime": "08:00", "closeTime": "12:00"}
                                  ]
                                }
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
}
