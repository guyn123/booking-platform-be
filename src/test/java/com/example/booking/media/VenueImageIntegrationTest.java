package com.example.booking.media;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class VenueImageIntegrationTest {

    private static final byte[] SAMPLE_PNG = new byte[]{
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52
    };

    private static final byte[] SAMPLE_JPEG = new byte[]{
            (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0,
            0x00, 0x10, 0x4A, 0x46, 0x49, 0x46, 0x00, 0x01
    };

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void uploadUpdateReorderServeDeleteAndTenantRbacIsolation() throws Exception {
        OwnerVenueSetup ownerA = createOwnerWithVenueAndCourt("owner.img.a@example.com", "fitzone-img-a");
        OwnerVenueSetup ownerB = createOwnerWithVenueAndCourt("owner.img.b@example.com", "fitzone-img-b");

        // 1. Spoofed SVG disguised as image/jpeg MUST be rejected (400 INVALID_IMAGE_FILE)
        MockMultipartFile spoofedSvg = new MockMultipartFile(
                "file", "evil.jpg", "image/jpeg",
                "<svg xmlns='http://www.w3.org/2000/svg' onload='alert(1)'></svg>".getBytes(StandardCharsets.UTF_8)
        );
        mockMvc.perform(multipart("/api/v1/owner/venues/" + ownerA.venueId() + "/images")
                        .file(spoofedSvg)
                        .header("Authorization", "Bearer " + ownerA.token()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_IMAGE_FILE"));

        // 2. Upload general venue cover PNG
        MockMultipartFile venuePng = new MockMultipartFile("file", "cover.png", "image/png", SAMPLE_PNG);
        MvcResult upload1Res = mockMvc.perform(multipart("/api/v1/owner/venues/" + ownerA.venueId() + "/images")
                        .file(venuePng)
                        .param("altText", "Mặt tiền sân FitZone")
                        .header("Authorization", "Bearer " + ownerA.token()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.contentType").value("image/png"))
                .andExpect(jsonPath("$.data.altText").value("Mặt tiền sân FitZone"))
                .andExpect(jsonPath("$.data.sortOrder").value(0))
                .andExpect(jsonPath("$.data.resourceId").isEmpty())
                .andReturn();

        JsonNode img1 = objectMapper.readTree(upload1Res.getResponse().getContentAsString()).path("data");
        String img1Id = img1.path("id").asString();
        String img1Url = img1.path("url").asString();
        assertThat(img1Url).isEqualTo("/api/v1/public/images/" + img1Id);

        // 3. Upload court-specific JPEG linked to resourceId
        MockMultipartFile courtJpeg = new MockMultipartFile("file", "court1.jpg", "image/jpeg", SAMPLE_JPEG);
        MvcResult upload2Res = mockMvc.perform(multipart("/api/v1/owner/venues/" + ownerA.venueId() + "/images")
                        .file(courtJpeg)
                        .param("resourceId", ownerA.resourceId())
                        .param("altText", "Thảm sân 01")
                        .header("Authorization", "Bearer " + ownerA.token()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.contentType").value("image/jpeg"))
                .andExpect(jsonPath("$.data.resourceId").value(ownerA.resourceId()))
                .andExpect(jsonPath("$.data.resourceName").value("Sân Ảnh 01"))
                .andExpect(jsonPath("$.data.sortOrder").value(1))
                .andReturn();

        String img2Id = objectMapper.readTree(upload2Res.getResponse().getContentAsString())
                .path("data").path("id").asString();

        // 4. Public image endpoint serves exact bytes with nosniff header (no auth required)
        mockMvc.perform(get(img1Url))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_PNG))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(content().bytes(SAMPLE_PNG));

        // 5. Public venue detail exposes venue images AND court-specific images
        mockMvc.perform(get("/api/v1/public/venues/fitzone-img-a"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.images.length()").value(2))
                .andExpect(jsonPath("$.data.images[0].id").value(img1Id))
                .andExpect(jsonPath("$.data.resources[0].images.length()").value(1))
                .andExpect(jsonPath("$.data.resources[0].images[0].id").value(img2Id));

        // 6. Reorder images -> img2 becomes cover (sortOrder = 0)
        mockMvc.perform(put("/api/v1/owner/venues/" + ownerA.venueId() + "/images/reorder")
                        .header("Authorization", "Bearer " + ownerA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"imageIds\":[\"" + img2Id + "\",\"" + img1Id + "\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(img2Id))
                .andExpect(jsonPath("$.data[0].sortOrder").value(0))
                .andExpect(jsonPath("$.data[1].id").value(img1Id))
                .andExpect(jsonPath("$.data[1].sortOrder").value(1));

        // 7. Update altText & clearResourceId
        mockMvc.perform(patch("/api/v1/owner/venues/" + ownerA.venueId() + "/images/" + img2Id)
                        .header("Authorization", "Bearer " + ownerA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"altText\":\"Ảnh bìa mới\",\"clearResourceId\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.altText").value("Ảnh bìa mới"))
                .andExpect(jsonPath("$.data.resourceId").isEmpty());

        // 8. Cross-tenant isolation: Owner B cannot access or delete Owner A's images
        mockMvc.perform(get("/api/v1/owner/venues/" + ownerA.venueId() + "/images")
                        .header("Authorization", "Bearer " + ownerB.token()))
                .andExpect(status().isNotFound());

        mockMvc.perform(delete("/api/v1/owner/venues/" + ownerA.venueId() + "/images/" + img1Id)
                        .header("Authorization", "Bearer " + ownerB.token()))
                .andExpect(status().isNotFound());

        // 9. Delete image -> removed from DB and public GET returns 404
        mockMvc.perform(delete("/api/v1/owner/venues/" + ownerA.venueId() + "/images/" + img1Id)
                        .header("Authorization", "Bearer " + ownerA.token()))
                .andExpect(status().isOk());

        mockMvc.perform(get(img1Url))
                .andExpect(status().isNotFound());
    }

    private OwnerVenueSetup createOwnerWithVenueAndCourt(String email, String slug) throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("{\"fullName\":\"Owner\",\"email\":\"%s\",\"password\":\"Password@123\"}", email)))
                .andExpect(status().isCreated());

        String customerToken = login(email);

        mockMvc.perform(post("/api/v1/owner/tenant")
                        .header("Authorization", "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Tenant " + slug + "\",\"businessType\":\"SPORTS\"}"))
                .andExpect(status().isCreated());

        String ownerToken = login(email);

        MvcResult venueRes = mockMvc.perform(post("/api/v1/owner/venues")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("""
                                {
                                  "slug": "%s",
                                  "name": "Cơ sở %s",
                                  "address": "123 Đường Ảnh",
                                  "city": "TP. HCM"
                                }
                                """, slug, slug)))
                .andExpect(status().isCreated())
                .andReturn();
        String venueId = objectMapper.readTree(venueRes.getResponse().getContentAsString())
                .path("data").path("id").asString();

        MvcResult typesRes = mockMvc.perform(post("/api/v1/owner/resource-types")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("""
                                {
                                  "code": "BADMINTON_%s",
                                  "name": "Cầu lông",
                                  "category": "THE_THAO",
                                  "slotMinutes": 60
                                }
                                """, slug.replace("-", "_").toUpperCase())))
                .andExpect(status().isCreated())
                .andReturn();
        String rtId = objectMapper.readTree(typesRes.getResponse().getContentAsString())
                .path("data").path("id").asString();

        MvcResult resourceRes = mockMvc.perform(post("/api/v1/owner/venues/" + venueId + "/resources")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("""
                                {
                                  "resourceTypeId": "%s",
                                  "name": "Sân Ảnh 01",
                                  "capacity": 4,
                                  "active": true
                                }
                                """, rtId)))
                .andExpect(status().isCreated())
                .andReturn();
        String resourceId = objectMapper.readTree(resourceRes.getResponse().getContentAsString())
                .path("data").path("id").asString();

        return new OwnerVenueSetup(ownerToken, venueId, resourceId);
    }

    private String login(String email) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("{\"email\":\"%s\",\"password\":\"Password@123\"}", email)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString())
                .path("data").path("accessToken").asString();
    }

    private record OwnerVenueSetup(String token, String venueId, String resourceId) {
    }
}
