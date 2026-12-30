package com.example.booking.staff;

import com.example.booking.auth.entity.AppUser;
import com.example.booking.auth.entity.enums.UserRole;
import com.example.booking.auth.entity.enums.UserStatus;
import com.example.booking.auth.repository.AppUserRepository;
import com.example.booking.notification.repository.EmailOutboxRepository;
import com.example.booking.staff.repository.StaffInvitationRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class StaffInvitationAndRbacIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AppUserRepository appUserRepository;

    @Autowired
    private StaffInvitationRepository staffInvitationRepository;

    @Autowired
    private EmailOutboxRepository emailOutboxRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Test
    void fullInvitationLifecycleAndOwnerVsStaffRbacIsolation() throws Exception {
        // 1. Setup Owner A + Tenant A + Venue A
        OwnerSetup ownerA = registerAndCreateTenantWithVenue("owner.staff.a@example.com", "Chủ Sân A", "fitzone-staff-a");
        OwnerSetup ownerB = registerAndCreateTenantWithVenue("owner.staff.b@example.com", "Chủ Sân B", "fitzone-staff-b");

        // 2. Owner A invites a brand-new staff email
        MvcResult inviteRes = mockMvc.perform(post("/api/v1/owner/staff/invitations")
                        .header("Authorization", "Bearer " + ownerA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "letan.a@example.com",
                                  "expiresInHours": 72
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.invitation.email").value("letan.a@example.com"))
                .andExpect(jsonPath("$.data.invitation.status").value("PENDING"))
                .andExpect(jsonPath("$.data.inviteToken").isNotEmpty())
                .andReturn();

        JsonNode inviteData = objectMapper.readTree(inviteRes.getResponse().getContentAsString()).path("data");
        String invitationId = inviteData.path("invitation").path("id").asString();
        String firstToken = inviteData.path("inviteToken").asString();

        assertThat(emailOutboxRepository.findAll())
                .anyMatch(m -> "STAFF_INVITATION".equals(m.getTemplate()) && "letan.a@example.com".equals(m.getToEmail()));

        // 3. Resend rotates token -> old token becomes invalid (404), new token works
        MvcResult resendRes = mockMvc.perform(post("/api/v1/owner/staff/invitations/" + invitationId + "/resend")
                        .header("Authorization", "Bearer " + ownerA.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.inviteToken").isNotEmpty())
                .andReturn();
        String rotatedToken = objectMapper.readTree(resendRes.getResponse().getContentAsString())
                .path("data").path("inviteToken").asString();
        assertThat(rotatedToken).isNotEqualTo(firstToken);

        mockMvc.perform(get("/api/v1/public/staff-invitations/" + firstToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("INVITATION_NOT_FOUND"));

        // 4. Public inspect with rotated token
        mockMvc.perform(get("/api/v1/public/staff-invitations/" + rotatedToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.tenantName").value("FitZone Chủ Sân A"))
                .andExpect(jsonPath("$.data.email").value("letan.a@example.com"))
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.existingAccount").value(false))
                .andExpect(jsonPath("$.data.existingAccountEligible").value(true));

        // 5. Accept invitation -> creates STAFF account + returns JWT tokens
        MvcResult acceptRes = mockMvc.perform(post("/api/v1/public/staff-invitations/" + rotatedToken + "/accept")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Lễ Tân Ca Sáng",
                                  "phone": "0912000111",
                                  "password": "StaffPassword@123"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.data.refreshToken").isNotEmpty())
                .andExpect(jsonPath("$.data.user.role").value("STAFF"))
                .andExpect(jsonPath("$.data.user.fullName").value("Lễ Tân Ca Sáng"))
                .andReturn();

        JsonNode staffAuth = objectMapper.readTree(acceptRes.getResponse().getContentAsString()).path("data");
        String staffAccessToken = staffAuth.path("accessToken").asString();
        String staffRefreshToken = staffAuth.path("refreshToken").asString();
        String staffUserId = staffAuth.path("user").path("id").asString();

        // Replay accept must fail 409 INVITATION_ALREADY_ACCEPTED
        mockMvc.perform(post("/api/v1/public/staff-invitations/" + rotatedToken + "/accept")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Replay",
                                  "password": "StaffPassword@123"
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVITATION_ALREADY_ACCEPTED"));

        // 6. Verify RBAC matrix: STAFF CAN operate daily schedule & flags
        mockMvc.perform(get("/api/v1/owner/tenant")
                        .header("Authorization", "Bearer " + staffAccessToken))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/manage/venues")
                        .header("Authorization", "Bearer " + staffAccessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].slug").value("fitzone-staff-a"));

        mockMvc.perform(get("/api/v1/manage/customer-flags")
                        .header("Authorization", "Bearer " + staffAccessToken))
                .andExpect(status().isOk());

        // 7. Verify RBAC matrix: STAFF is BLOCKED (403) on ALL OWNER-only endpoints
        mockMvc.perform(get("/api/v1/owner/staff")
                        .header("Authorization", "Bearer " + staffAccessToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/owner/staff/invitations")
                        .header("Authorization", "Bearer " + staffAccessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"illegal@example.com\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/v1/owner/tenant")
                        .header("Authorization", "Bearer " + staffAccessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Hacked Tenant\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/owner/venues/" + ownerA.venueId() + "/bank-account")
                        .header("Authorization", "Bearer " + staffAccessToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(delete("/api/v1/owner/venues/" + ownerA.venueId())
                        .header("Authorization", "Bearer " + staffAccessToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/owner/venues/" + ownerA.venueId() + "/resources")
                        .header("Authorization", "Bearer " + staffAccessToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/owner/venues/" + ownerA.venueId() + "/pricing-rules")
                        .header("Authorization", "Bearer " + staffAccessToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/owner/venues/" + ownerA.venueId() + "/policies")
                        .header("Authorization", "Bearer " + staffAccessToken))
                .andExpect(status().isForbidden());

        // 8. Cross-tenant isolation: Owner B cannot view or mutate Owner A's staff
        mockMvc.perform(patch("/api/v1/owner/staff/" + staffUserId + "/status")
                        .header("Authorization", "Bearer " + ownerB.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"LOCKED\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("STAFF_NOT_FOUND"));

        mockMvc.perform(delete("/api/v1/owner/staff/" + staffUserId)
                        .header("Authorization", "Bearer " + ownerB.token()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("STAFF_NOT_FOUND"));

        // 9. Owner A locks staff -> login fails 403 ACCOUNT_LOCKED and old refresh token is revoked (401)
        mockMvc.perform(patch("/api/v1/owner/staff/" + staffUserId + "/status")
                        .header("Authorization", "Bearer " + ownerA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"LOCKED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("LOCKED"));

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "letan.a@example.com",
                                  "password": "StaffPassword@123"
                                }
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCOUNT_LOCKED"));

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + staffRefreshToken + "\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("REFRESH_TOKEN_EXPIRED"));

        // 10. Owner A unlocks and then removes staff -> demoted cleanly back to CUSTOMER with null tenantId
        mockMvc.perform(patch("/api/v1/owner/staff/" + staffUserId + "/status")
                        .header("Authorization", "Bearer " + ownerA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACTIVE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));

        mockMvc.perform(delete("/api/v1/owner/staff/" + staffUserId)
                        .header("Authorization", "Bearer " + ownerA.token()))
                .andExpect(status().isOk());

        AppUser demoted = appUserRepository.findById(UUID.fromString(staffUserId)).orElseThrow();
        assertThat(demoted.getRole()).isEqualTo(UserRole.CUSTOMER);
        assertThat(demoted.getTenantId()).isNull();
    }

    @Test
    void existingCustomerAccountUpgradeRequiresCorrectPassword() throws Exception {
        OwnerSetup owner = registerAndCreateTenantWithVenue("owner.upgrade@example.com", "Chủ Sân Upgrade", "fitzone-upgrade");

        // Pre-existing CUSTOMER account
        AppUser existingCustomer = appUserRepository.saveAndFlush(AppUser.builder()
                .email("khach.cu@example.com")
                .passwordHash(passwordEncoder.encode("CustomerPass@123"))
                .fullName("Nguyễn Khách Cũ")
                .role(UserRole.CUSTOMER)
                .status(UserStatus.ACTIVE)
                .build());

        MvcResult inviteRes = mockMvc.perform(post("/api/v1/owner/staff/invitations")
                        .header("Authorization", "Bearer " + owner.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"khach.cu@example.com\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        String token = objectMapper.readTree(inviteRes.getResponse().getContentAsString())
                .path("data").path("inviteToken").asString();

        // Inspect shows existingAccount=true & eligible=true
        mockMvc.perform(get("/api/v1/public/staff-invitations/" + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.existingAccount").value(true))
                .andExpect(jsonPath("$.data.existingAccountEligible").value(true));

        // Wrong password fails 401
        mockMvc.perform(post("/api/v1/public/staff-invitations/" + token + "/accept")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"WrongPassword@1\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));

        // Correct password upgrades to STAFF under owner's tenant
        mockMvc.perform(post("/api/v1/public/staff-invitations/" + token + "/accept")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"CustomerPass@123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.role").value("STAFF"))
                .andExpect(jsonPath("$.data.user.id").value(existingCustomer.getId().toString()));

        AppUser upgraded = appUserRepository.findById(existingCustomer.getId()).orElseThrow();
        assertThat(upgraded.getRole()).isEqualTo(UserRole.STAFF);
        assertThat(upgraded.getTenantId()).isNotNull();
        assertThat(staffInvitationRepository.findAllByTenantIdOrderByCreatedAtDesc(upgraded.getTenantId()))
                .hasSize(1)
                .allMatch(inv -> inv.getAcceptedAt() != null);
    }

    private OwnerSetup registerAndCreateTenantWithVenue(String email, String fullName, String slug) throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("""
                                {
                                  "fullName": "%s",
                                  "email": "%s",
                                  "password": "Password@123"
                                }
                                """, fullName, email)))
                .andExpect(status().isCreated());

        String customerToken = loginAndGetAccessToken(email, "Password@123");

        mockMvc.perform(post("/api/v1/owner/tenant")
                        .header("Authorization", "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("""
                                {
                                  "name": "FitZone %s",
                                  "businessType": "SPORTS"
                                }
                                """, fullName)))
                .andExpect(status().isCreated());

        String ownerToken = loginAndGetAccessToken(email, "Password@123");

        MvcResult venueRes = mockMvc.perform(post("/api/v1/owner/venues")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("""
                                {
                                  "slug": "%s",
                                  "name": "Sân %s",
                                  "address": "123 Đường Test",
                                  "city": "TP. HCM"
                                }
                                """, slug, fullName)))
                .andExpect(status().isCreated())
                .andReturn();

        String venueId = objectMapper.readTree(venueRes.getResponse().getContentAsString())
                .path("data").path("id").asString();
        return new OwnerSetup(ownerToken, venueId);
    }

    private String loginAndGetAccessToken(String email, String password) throws Exception {
        MvcResult loginRes = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("""
                                {
                                  "email": "%s",
                                  "password": "%s"
                                }
                                """, email, password)))
                .andExpect(status().isOk())
                .andReturn();

        return objectMapper.readTree(loginRes.getResponse().getContentAsString())
                .path("data").path("accessToken").asString();
    }

    private record OwnerSetup(String token, String venueId) {
    }
}
