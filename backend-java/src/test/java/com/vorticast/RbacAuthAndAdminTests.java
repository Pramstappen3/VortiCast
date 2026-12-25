package com.vorticast;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vorticast.client.MlServiceClient;
import com.vorticast.repository.AdminAuditLogRepository;
import com.vorticast.repository.AuthSessionRepository;
import com.vorticast.repository.SatelliteAnalysisRecordRepository;
import com.vorticast.repository.SatelliteImageRepository;
import com.vorticast.repository.UserAccountRepository;
import com.vorticast.service.AuthService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@SuppressWarnings("null")
class RbacAuthAndAdminTests {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private AuthService authService;
    @Autowired
    private UserAccountRepository userRepository;
    @Autowired
    private AuthSessionRepository sessionRepository;
    @Autowired
    private SatelliteImageRepository imageRepository;
    @Autowired
    private SatelliteAnalysisRecordRepository analysisRepository;
    @Autowired
    private AdminAuditLogRepository auditRepository;
    @MockitoBean
    private MlServiceClient mlServiceClient;

    private String userToken;
    private String adminToken;

    @BeforeEach
    void setup() throws Exception {
        auditRepository.deleteAll();
        analysisRepository.deleteAll();
        imageRepository.deleteAll();
        sessionRepository.deleteAll();
        userRepository.deleteAll();

        authService.provisionAccount("regular_user", "UserPass123!", "USER", "Regular User");
        authService.provisionAccount("admin_user", "AdminPass123!", "ADMIN", "Admin User");

        userToken = authService.login("regular_user", "UserPass123!").token();
        adminToken = loginAndGetToken("admin_user", "AdminPass123!");
    }

    private String loginAndGetToken(String username, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode node = objectMapper.readTree(res.getResponse().getContentAsString());
        return node.get("token").asText();
    }

    @Test
    void invalidCredentialsAndPublicRegistrationCannotEscalateRole() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"admin_user\",\"password\":\"wrong\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("INVALID_CREDENTIALS"));

        mockMvc.perform(post("/api/v1/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"attacker\",\"password\":\"Pass12345!\",\"role\":\"ADMIN\"}"))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"regular_user\",\"password\":\"UserPass123!\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("ADMIN_ONLY"));
    }

    @Test
    void userManagementIsRemoved() throws Exception {
        mockMvc.perform(get("/api/v1/admin/users").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isNotFound());
    }

    @Test
    void unauthenticatedAndUserRoleBlockedFromAdminEndpoints() throws Exception {
        mockMvc.perform(post("/api/v1/admin/cyclones")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"external_id\":\"2026_X\",\"basin\":\"EP\"}"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/admin/cyclones")
                .header("Authorization", "Bearer " + userToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"external_id\":\"2026_X\",\"basin\":\"EP\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/v1/admin/cyclones/1")
                .header("Authorization", "Bearer " + userToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"HACKED\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(delete("/api/v1/admin/cyclones/1")
                .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isForbidden());

        MockMultipartFile file = new MockMultipartFile("file", "sat.png", "image/png", new byte[] { 1, 2, 3, 4 });
        mockMvc.perform(multipart("/api/v1/admin/storms/1/satellite-images").file(file)
                .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/admin/satellite-images/1/analyze")
                .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/admin/audit-logs")
                .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void tokenNotStoredInPlaintextAndExpiredOrUnknownSessionsRejected() throws Exception {
        // Token stored as 64-char SHA-256 hex, never plaintext
        assertThat(sessionRepository.findAll())
                .isNotEmpty()
                .allSatisfy(s -> {
                    assertThat(s.getTokenHash()).hasSize(64);
                    assertThat(s.getTokenHash()).isNotEqualTo(userToken);
                    assertThat(s.getTokenHash()).isNotEqualTo(adminToken);
                });

        // Unknown username -> 401
        mockMvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"nobody\",\"password\":\"Pass12345!\"}"))
                .andExpect(status().isUnauthorized());

        // Expired session -> 401
        sessionRepository.findAll().forEach(s -> {
            s.setExpiresAtUtc(java.time.Instant.now().minusSeconds(60));
            sessionRepository.save(s);
        });
        mockMvc.perform(get("/api/v1/auth/me")
                .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void uploadValidationRejectsBadMimeEmptyFileAndSanitizesPathTraversal() throws Exception {
        MvcResult createRes = mockMvc.perform(post("/api/v1/admin/cyclones")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"external_id\":\"2026_UP_01\",\"name\":\"BRAVO\",\"basin\":\"NA\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        int stormId = objectMapper.readTree(createRes.getResponse().getContentAsString()).get("id").asInt();

        MockMultipartFile badMime = new MockMultipartFile("file", "bad.txt", "text/plain", "hello".getBytes());
        mockMvc.perform(multipart("/api/v1/admin/storms/" + stormId + "/satellite-images").file(badMime)
                .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("UNSUPPORTED_MEDIA_TYPE"));

        MockMultipartFile emptyFile = new MockMultipartFile("file", "empty.png", "image/png", new byte[0]);
        mockMvc.perform(multipart("/api/v1/admin/storms/" + stormId + "/satellite-images").file(emptyFile)
                .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("INVALID_FILE"));

        MockMultipartFile traversal = new MockMultipartFile("file", "../../etc/passwd.png", "image/png",
                new byte[] { 1, 2, 3 });
        mockMvc.perform(multipart("/api/v1/admin/storms/" + stormId + "/satellite-images").file(traversal)
                .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.original_filename").value("passwd.png"));

        imageRepository.deleteAll();
    }

    @Test
    void adminCycloneCrudSatelliteUploadAnalysisAndLogoutWork() throws Exception {
        // Admin creates cyclone
        MvcResult createRes = mockMvc.perform(post("/api/v1/admin/cyclones")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"external_id\":\"2026_ADMIN_01\",\"name\":\"ALFA\",\"basin\":\"EP\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("ALFA"))
                .andReturn();
        int stormId = objectMapper.readTree(createRes.getResponse().getContentAsString()).get("id").asInt();

        // Admin updates cyclone
        mockMvc.perform(put("/api/v1/admin/cyclones/" + stormId)
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"ALFA_UPDATED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("ALFA_UPDATED"));

        // Admin uploads satellite image
        MockMultipartFile file = new MockMultipartFile("file", "cyclone.png", "image/png",
                new byte[] { 10, 20, 30, 40 });
        MvcResult upRes = mockMvc.perform(multipart("/api/v1/admin/storms/" + stormId + "/satellite-images").file(file)
                .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.original_filename").value("cyclone.png"))
                .andReturn();
        int imageId = objectMapper.readTree(upRes.getResponse().getContentAsString()).get("id").asInt();

        // Admin triggers analysis (gracefully records FAILED when ml-service is offline
        // in test)
        mockMvc.perform(post("/api/v1/admin/satellite-images/" + imageId + "/analyze")
                .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FAILED"));

        // Regular user can view uploaded satellite images & analysis status
        mockMvc.perform(get("/api/v1/storms/" + stormId + "/satellite-images")
                .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1));

        // Audit logs recorded
        assertThat(auditRepository.count()).isGreaterThanOrEqualTo(4);

        // Logout revokes session
        mockMvc.perform(post("/api/v1/auth/logout")
                .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/auth/me")
                .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isUnauthorized());

        analysisRepository.deleteAll();
        imageRepository.deleteAll();
    }
}
