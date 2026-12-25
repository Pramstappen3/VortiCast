package com.vorticast;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.vorticast.entity.Storm;
import com.vorticast.repository.SatelliteAnalysisRecordRepository;
import com.vorticast.repository.SatelliteImageRepository;
import com.vorticast.repository.StormRepository;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = "vorticast.internal-import-token=test-ingest-token")
@SuppressWarnings("null")
class LiveSatelliteIngestionTests {

    private static final AtomicBoolean ML_IS_UP = new AtomicBoolean(true);
    private static final AtomicReference<String> LAST_REQUEST = new AtomicReference<>("");
    private static HttpServer mlService;

    @Autowired private MockMvc mockMvc;
    @Autowired private StormRepository stormRepository;
    @Autowired private SatelliteImageRepository imageRepository;
    @Autowired private SatelliteAnalysisRecordRepository analysisRepository;
    private Integer stormId;

    @DynamicPropertySource
    static void mlService(DynamicPropertyRegistry registry) throws IOException {
        mlService = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        mlService.createContext("/ml/v1/satellite/classify", exchange -> {
            LAST_REQUEST.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] body = "{\"predicted_t_number\":\"T4\",\"confidence_score\":0.5,\"estimated_wind_kts\":61.5,\"model_name\":\"m\",\"model_version\":\"1\"}"
                .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(ML_IS_UP.get() ? 200 : 503, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        mlService.start();
        registry.add("vorticast.ml-service.base-url",
            () -> "http://localhost:" + mlService.getAddress().getPort() + "/ml/v1");
    }

    @AfterAll
    static void stopMlService() {
        mlService.stop(0);
    }

    @BeforeEach
    void createStorm() {
        ML_IS_UP.set(true);
        Storm storm = new Storm();
        storm.setExternalId("LIVE_TEST");
        storm.setBasin("SP");
        stormId = stormRepository.save(storm).getId();
    }

    @AfterEach
    void cleanUp() {
        analysisRepository.deleteAll();
        imageRepository.deleteAll();
        stormRepository.deleteById(stormId);
    }

    private MockMultipartHttpServletRequestBuilder send(String type) {
        return send(type, "2026-12-20T01:30:00Z");
    }

    private MockMultipartHttpServletRequestBuilder send(String type, String capturedAt) {
        MockMultipartHttpServletRequestBuilder request = multipart("/api/v1/internal/ingestion/satellite-images")
            .file(new MockMultipartFile("file", "x.jpg", type, new byte[] {1, 2, 3}));
        request.param("storm_id", String.valueOf(stormId))
            .param("source", "NASA_VIIRS_NOAA20")
            .param("captured_at_utc", capturedAt);
        return request;
    }

    @Test
    void theInfraredImageOfThePassGoesToTheModel() throws Exception {
        byte[] heat = {4, 5, 6};
        mockMvc.perform(send("image/jpeg").file(new MockMultipartFile("infrared", "i.png", "image/png", heat))
                .header("X-Internal-Token", "test-ingest-token"))
            .andExpect(jsonPath("$.status").value("COMPLETED"));
        assertThat(LAST_REQUEST.get())
            .contains("\"infrared_base64\":\"" + Base64.getEncoder().encodeToString(heat) + "\"");

        mockMvc.perform(send("image/jpeg").file(new MockMultipartFile("infrared", "i.jpg", "image/jpeg", heat))
                .header("X-Internal-Token", "test-ingest-token"))
            .andExpect(status().isBadRequest());
    }

    @Test
    void needsTheInternalToken() throws Exception {
        mockMvc.perform(send("image/jpeg")).andExpect(status().isUnauthorized());
        mockMvc.perform(send("image/jpeg").header("X-Internal-Token", "wrong")).andExpect(status().isForbidden());
        assertThat(imageRepository.count()).isZero();
    }

    @Test
    void storesAndAnalysesEachPassOnce() throws Exception {
        mockMvc.perform(send("image/jpeg").header("X-Internal-Token", "test-ingest-token"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("COMPLETED"))
            .andExpect(jsonPath("$.predicted_t_number").value("T4"));
        mockMvc.perform(send("image/jpeg").header("X-Internal-Token", "test-ingest-token"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("ALREADY_ANALYZED"));

        assertThat(imageRepository.count()).isEqualTo(1);
        assertThat(analysisRepository.count()).isEqualTo(1);
        mockMvc.perform(get("/api/v1/storms/" + stormId + "/satellite-images"))
            .andExpect(jsonPath("$.items[0].source").value("NASA_VIIRS_NOAA20"))
            .andExpect(jsonPath("$.items[0].captured_at_utc").value("2026-12-20T01:30:00Z"))
            .andExpect(jsonPath("$.items[0].latest_analysis.predicted_t_number").value("T4"));
    }

    @Test
    void aFailedAnalysisIsRetriedWithoutASecondImage() throws Exception {
        ML_IS_UP.set(false);
        mockMvc.perform(send("image/jpeg").header("X-Internal-Token", "test-ingest-token"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("FAILED"));
        ML_IS_UP.set(true);
        mockMvc.perform(send("image/jpeg").header("X-Internal-Token", "test-ingest-token"))
            .andExpect(jsonPath("$.status").value("COMPLETED"));
        assertThat(imageRepository.count()).isEqualTo(1);
    }

    @Test
    void earlierPassesOfTheLastThreeDaysGoToTheModel() throws Exception {
        for (String time : List.of("2026-12-17T01:30:00Z", "2026-12-20T01:30:00Z", "2026-12-21T07:30:00Z", "2026-12-20T13:30:00Z")) {
            mockMvc.perform(send("image/jpeg", time)
                    .file(new MockMultipartFile("infrared", "i.png", "image/png", new byte[] {4}))
                    .header("X-Internal-Token", "test-ingest-token"))
                .andExpect(jsonPath("$.status").value("COMPLETED"));
        }
        // Sent last: the pass at 13:30 sees the one 12 hours before it, not the older or the later one
        assertThat(new ObjectMapper().readTree(LAST_REQUEST.get()).get("earlier_winds").toString())
            .contains("\"hours_ago\":12.0").contains("\"wind_kts\":61.5").doesNotContain("},{");
    }

    @Test
    void rejectsFilesThatAreNotImages() throws Exception {
        mockMvc.perform(send("text/html").header("X-Internal-Token", "test-ingest-token"))
            .andExpect(status().isBadRequest());
    }
}
