package com.example.booking.admin;

import com.example.booking.audit.repository.AuditLogRepository;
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
import com.example.booking.resource.entity.Resource;
import com.example.booking.resource.entity.ResourceType;
import com.example.booking.resource.entity.enums.ResourceCategory;
import com.example.booking.resource.repository.ResourceRepository;
import com.example.booking.resource.repository.ResourceTypeRepository;
import com.example.booking.staff.repository.StaffInvitationRepository;
import com.example.booking.tenant.entity.Plan;
import com.example.booking.tenant.repository.PlanRepository;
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
import java.util.UUID;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SuperAdminAndAuditIntegrationTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private AuditLogRepository auditLogRepository;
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
    private CustomerFlagRepository customerFlagRepository;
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

    private String adminToken;

    @BeforeEach
    void setUp() throws Exception {
        cleanAll();
        planRepository.save(Plan.defaultFreePlan());
        planRepository.save(Plan.builder()
                .code("PRO")
                .name("Chuyên nghiệp")
                .maxResources(30)
                .hasReports(true)
                .priceVndPerMonth(499_000L)
                .active(true)
                .build());

        appUserRepository.save(AppUser.builder()
                .email("superadmin@datcho.vn")
                .passwordHash(passwordEncoder.encode("AdminPass123!"))
                .fullName("Quản Trị Hệ Thống")
                .role(UserRole.SUPER_ADMIN)
                .status(UserStatus.ACTIVE)
                .emailVerifiedAt(Instant.now())
                .build());

        adminToken = loginAndGetAccessToken("superadmin@datcho.vn", "AdminPass123!");
    }

    @AfterEach
    void tearDown() {
        cleanAll();
    }

    private void cleanAll() {
        auditLogRepository.deleteAll();
        paymentRepository.deleteAll();
        bookingEventRepository.deleteAll();
        bookingRepository.deleteAll();
        pricingRuleRepository.deleteAll();
        bookingPolicyRepository.deleteAll();
        customerFlagRepository.deleteAll();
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
    void adminEndpoints_enforceStrictSuperAdminRbac() throws Exception {
        // Unauthenticated -> 401
        mockMvc.perform(get("/api/v1/admin/overview")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/admin/plans")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/admin/tenants")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/admin/resource-types")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/admin/audit-logs")).andExpect(status().isUnauthorized());

        // CUSTOMER -> 403
        String customerToken = registerAndLogin("khach@admin-rbac.vn", "Pass1234!", "Khách Thường");
        mockMvc.perform(get("/api/v1/admin/overview").header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/admin/audit-logs").header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isForbidden());

        // OWNER -> 403
        OwnerContext owner = registerOnboardOwner("owner@admin-rbac.vn", "Chủ Sân", "FitZone Org");
        mockMvc.perform(get("/api/v1/admin/overview").header("Authorization", "Bearer " + owner.accessToken()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/admin/plans").header("Authorization", "Bearer " + owner.accessToken()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/admin/tenants").header("Authorization", "Bearer " + owner.accessToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/admin/resource-types").header("Authorization", "Bearer " + owner.accessToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/admin/audit-logs").header("Authorization", "Bearer " + owner.accessToken))
                .andExpect(status().isForbidden());

        // SUPER_ADMIN -> 200
        mockMvc.perform(get("/api/v1/admin/overview").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalTenants").value(1))
                .andExpect(jsonPath("$.data.activePlans").value(2));
    }

    @Test
    void planManagement_createUpdateProtectFreeAndRecordAuditLogs() throws Exception {
        // Create ENTERPRISE unlimited plan
        mockMvc.perform(post("/api/v1/admin/plans")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "enterprise",
                                  "name": "Doanh nghiệp",
                                  "maxResources": null,
                                  "hasReports": true,
                                  "priceVndPerMonth": 1490000,
                                  "active": true
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.code").value("ENTERPRISE"))
                .andExpect(jsonPath("$.data.maxResources").value(nullValue()))
                .andExpect(jsonPath("$.data.hasReports").value(true))
                .andExpect(jsonPath("$.data.priceVndPerMonth").value(1490000));

        // Duplicate plan code -> 409
        mockMvc.perform(post("/api/v1/admin/plans")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "ENTERPRISE",
                                  "name": "Trùng mã",
                                  "maxResources": 50,
                                  "hasReports": true,
                                  "priceVndPerMonth": 1000000
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PLAN_CODE_ALREADY_EXISTS"));

        // Update ENTERPRISE plan
        mockMvc.perform(put("/api/v1/admin/plans/ENTERPRISE")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Doanh nghiệp Plus",
                                  "maxResources": 100,
                                  "hasReports": true,
                                  "priceVndPerMonth": 1990000,
                                  "active": true
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Doanh nghiệp Plus"))
                .andExpect(jsonPath("$.data.maxResources").value(100));

        // Cannot deactivate default FREE plan -> 409 PLAN_IN_USE
        mockMvc.perform(put("/api/v1/admin/plans/FREE")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Miễn phí",
                                  "maxResources": 5,
                                  "hasReports": false,
                                  "priceVndPerMonth": 0,
                                  "active": false
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PLAN_IN_USE"));

        // Verify audit logs recorded PLAN_CREATED and PLAN_UPDATED
        mockMvc.perform(get("/api/v1/admin/audit-logs")
                        .param("targetType", "PLAN")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalItems").value(2))
                .andExpect(jsonPath("$.data.items[*].action", containsInAnyOrder("PLAN_CREATED", "PLAN_UPDATED")))
                .andExpect(jsonPath("$.data.items[0].actorEmail").value("superadmin@datcho.vn"));
    }

    @Test
    void tenantGovernance_upgradePlanUnlocksReportsAndSuspendRevokesSessionsAndHidesPublicVenue() throws Exception {
        OwnerContext owner = registerOnboardOwner("owner@tenant-gov.vn", "Nguyễn Văn A", "Arena Cầu Giấy");
        String venueId = createVenue(owner.accessToken(), "arena-cau-giay", "Arena Cầu Giấy");

        // Owner on FREE plan cannot view reports -> 403 REPORTS_NOT_INCLUDED_IN_PLAN
        mockMvc.perform(get("/api/v1/owner/reports/overview")
                        .header("Authorization", "Bearer " + owner.accessToken()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("REPORTS_NOT_INCLUDED_IN_PLAN"));

        // Super Admin lists tenants & sees owner info + venue count + v_tenant_resource_usage
        mockMvc.perform(get("/api/v1/admin/tenants")
                        .param("q", "Cau Giay")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalItems").value(1))
                .andExpect(jsonPath("$.data.items[0].name").value("Arena Cầu Giấy"))
                .andExpect(jsonPath("$.data.items[0].ownerEmail").value("owner@tenant-gov.vn"))
                .andExpect(jsonPath("$.data.items[0].venueCount").value(1))
                .andExpect(jsonPath("$.data.items[0].planCode").value("FREE"))
                .andExpect(jsonPath("$.data.items[0].hasReports").value(false));

        // Upgrade tenant to PRO -> owner immediately unlocks reports!
        mockMvc.perform(patch("/api/v1/admin/tenants/" + owner.tenantId() + "/plan")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "planCode": "PRO",
                                  "planExpiresAt": "2027-12-31T16:59:59Z"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.planCode").value("PRO"))
                .andExpect(jsonPath("$.data.hasReports").value(true));

        mockMvc.perform(get("/api/v1/owner/reports/overview")
                        .header("Authorization", "Bearer " + owner.accessToken()))
                .andExpect(status().isOk());

        // Suspending without reason -> 400
        mockMvc.perform(patch("/api/v1/admin/tenants/" + owner.tenantId() + "/status")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "status": "SUSPENDED", "suspendedReason": "   " }
                                """))
                .andExpect(status().isBadRequest());

        // Suspend tenant with reason -> revokes refresh tokens & hides public venue
        mockMvc.perform(patch("/api/v1/admin/tenants/" + owner.tenantId() + "/status")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "status": "SUSPENDED", "suspendedReason": "Vi phạm điều khoản thanh toán" }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SUSPENDED"))
                .andExpect(jsonPath("$.data.suspendedReason").value("Vi phạm điều khoản thanh toán"));

        // Owner's existing refresh token is revoked -> 401
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + owner.refreshToken() + "\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("REFRESH_TOKEN_EXPIRED"));

        // Public venue page is hidden -> 404
        mockMvc.perform(get("/api/v1/public/venues/arena-cau-giay"))
                .andExpect(status().isNotFound());

        // Reactivate tenant -> clears suspendedReason & restores public venue
        mockMvc.perform(patch("/api/v1/admin/tenants/" + owner.tenantId() + "/status")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "status": "ACTIVE" }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.suspendedReason").value(nullValue()));

        mockMvc.perform(get("/api/v1/public/venues/arena-cau-giay"))
                .andExpect(status().isOk());

        // Owner updates bank account -> audit log captures masked account no (no full plaintext)
        mockMvc.perform(put("/api/v1/owner/venues/" + venueId + "/bank-account")
                        .header("Authorization", "Bearer " + owner.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "bankBin": "970422",
                                  "bankAccountNo": "462005492005",
                                  "bankAccountName": "NGUYEN VAN A"
                                }
                                """))
                .andExpect(status().isOk());

        // Tenant detail shows venues, members, and tenant's recentAuditLogs (including bank update + plan + status)
        mockMvc.perform(get("/api/v1/admin/tenants/" + owner.tenantId())
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.venues", hasSize(1)))
                .andExpect(jsonPath("$.data.members", hasSize(1)))
                .andExpect(jsonPath("$.data.recentAuditLogs[*].action", hasItems(
                        "TENANT_PLAN_UPDATED",
                        "TENANT_STATUS_UPDATED",
                        "VENUE_BANK_ACCOUNT_UPDATED"
                )));

        // Audit log filter for VENUE_BANK_ACCOUNT_UPDATED confirms masked account number
        mockMvc.perform(get("/api/v1/admin/audit-logs")
                        .param("action", "VENUE_BANK_ACCOUNT_UPDATED")
                        .param("actorRole", "OWNER")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalItems").value(1))
                .andExpect(jsonPath("$.data.items[0].tenantName").value("Arena Cầu Giấy"))
                .andExpect(jsonPath("$.data.items[0].actorEmail").value("owner@tenant-gov.vn"))
                .andExpect(jsonPath("$.data.items[0].detail.bankAccountNoMasked").value("********2005"))
                .andExpect(jsonPath("$.data.availableActions", hasItem("VENUE_BANK_ACCOUNT_UPDATED")));
    }

    @Test
    void systemResourceTypes_crudPreventsDeleteWhenInUseAndIsolatesCustomTypes() throws Exception {
        // Create system resource type
        MvcResult createRes = mockMvc.perform(post("/api/v1/admin/resource-types")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "pickleball_pro",
                                  "name": "Sân Pickleball chuẩn",
                                  "category": "THE_THAO",
                                  "icon": "pickleball",
                                  "slotMinutes": 60,
                                  "attributeSchema": [{"key":"surface","label":"Mặt sân","type":"select","options":["Acrylic","Asphalt"]}],
                                  "filterSchema": [{"key":"surface","label":"Mặt sân","type":"select"}],
                                  "sortOrder": 5,
                                  "active": true
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.code").value("PICKLEBALL_PRO"))
                .andExpect(jsonPath("$.data.slotMinutes").value(60))
                .andReturn();

        UUID sysTypeId = UUID.fromString(
                objectMapper.readTree(createRes.getResponse().getContentAsString()).path("data").path("id").asText()
        );

        // Invalid slot minutes -> 400
        mockMvc.perform(post("/api/v1/admin/resource-types")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "BAD_SLOT",
                                  "name": "Lỗi slot",
                                  "category": "THE_THAO",
                                  "slotMinutes": 25
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_SLOT_MINUTES"));

        // Update system type
        mockMvc.perform(put("/api/v1/admin/resource-types/" + sysTypeId)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "PICKLEBALL_PRO",
                                  "name": "Sân Pickleball Quốc Tế",
                                  "category": "THE_THAO",
                                  "icon": "pickleball",
                                  "slotMinutes": 30,
                                  "sortOrder": 2,
                                  "active": true
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Sân Pickleball Quốc Tế"))
                .andExpect(jsonPath("$.data.slotMinutes").value(30));

        // Attach a resource to this system type -> deletion must fail with 409 RESOURCE_TYPE_IN_USE
        OwnerContext owner = registerOnboardOwner("owner@rt-admin.vn", "Chủ Sân PB", "PB Club");
        String venueId = createVenue(owner.accessToken(), "pb-club-hn", "PB Club HN");
        resourceRepository.save(Resource.builder()
                .tenantId(owner.tenantId())
                .venueId(UUID.fromString(venueId))
                .resourceTypeId(sysTypeId)
                .name("Sân PB 01")
                .capacity(4)
                .active(true)
                .build());

        mockMvc.perform(get("/api/v1/admin/resource-types")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].usageCount").value(1));

        mockMvc.perform(delete("/api/v1/admin/resource-types/" + sysTypeId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RESOURCE_TYPE_IN_USE"));

        // Tenant custom type is NOT editable or deletable via system endpoint -> 404
        ResourceType customType = resourceTypeRepository.save(ResourceType.builder()
                .tenantId(owner.tenantId())
                .code("TENANT_PRIVATE_TYPE")
                .name("Loại riêng")
                .category(ResourceCategory.HOC_TAP)
                .slotMinutes((short) 60)
                .build());

        mockMvc.perform(delete("/api/v1/admin/resource-types/" + customType.getId())
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isNotFound());

        // Create unused system type and delete it cleanly -> 200
        MvcResult unusedRes = mockMvc.perform(post("/api/v1/admin/resource-types")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "STUDY_BOOTH",
                                  "name": "Buồng học cá nhân",
                                  "category": "HOC_TAP",
                                  "slotMinutes": 60
                                }
                                """))
                .andExpect(status().isCreated())
                .andReturn();

        String unusedId = objectMapper.readTree(unusedRes.getResponse().getContentAsString())
                .path("data").path("id").asText();

        mockMvc.perform(delete("/api/v1/admin/resource-types/" + unusedId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/admin/audit-logs")
                        .param("action", "SYSTEM_RESOURCE_TYPE_DELETED")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalItems").value(1));
    }

    private record OwnerContext(UUID tenantId, String accessToken, String refreshToken) {
    }

    private OwnerContext registerOnboardOwner(String email, String fullName, String tenantName) throws Exception {
        String initialToken = registerAndLogin(email, "OwnerPass123!", fullName);
        MvcResult tenantRes = mockMvc.perform(post("/api/v1/owner/tenant")
                        .header("Authorization", "Bearer " + initialToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + tenantName + "\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        UUID tenantId = UUID.fromString(
                objectMapper.readTree(tenantRes.getResponse().getContentAsString()).path("data").path("id").asText()
        );
        // Re-login to get JWT containing tenantId + OWNER role and capture refreshToken
        MvcResult loginRes = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"OwnerPass123!\"}"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode data = objectMapper.readTree(loginRes.getResponse().getContentAsString()).path("data");
        return new OwnerContext(tenantId, data.path("accessToken").asText(), data.path("refreshToken").asText());
    }

    private String registerAndLogin(String email, String password, String fullName) throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "%s",
                                  "password": "%s",
                                  "fullName": "%s",
                                  "phone": "0901234567"
                                }
                                """.formatted(email, password, fullName)))
                .andExpect(status().isCreated());
        return loginAndGetAccessToken(email, password);
    }

    private String loginAndGetAccessToken(String email, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString())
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
                                  "address": "123 Cầu Giấy",
                                  "district": "Cầu Giấy",
                                  "city": "Hà Nội"
                                }
                                """.formatted(slug, name)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString())
                .path("data").path("id").asText();
    }
}
