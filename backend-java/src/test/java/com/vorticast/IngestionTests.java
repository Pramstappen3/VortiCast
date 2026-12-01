package com.vorticast;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.vorticast.repository.DataIngestionRunRepository;
import com.vorticast.repository.ObservationRepository;
import com.vorticast.repository.PredictionExplanationRepository;
import com.vorticast.repository.PredictionRepository;
import com.vorticast.repository.StormRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
    "vorticast.internal-import-token=test-ingest-token"
})
@SuppressWarnings("null")
class IngestionTests {

    @Autowired private MockMvc mockMvc;
    @Autowired private StormRepository stormRepository;
    @Autowired private ObservationRepository observationRepository;
    @Autowired private PredictionRepository predictionRepository;
    @Autowired private PredictionExplanationRepository explanationRepository;
    @Autowired private DataIngestionRunRepository ingestionRunRepository;

    @BeforeEach
    void setup() {
        explanationRepository.deleteAll();
        predictionRepository.deleteAll();
        observationRepository.deleteAll();
        stormRepository.deleteAll();
        ingestionRunRepository.deleteAll();
    }

    @Test
    void ingestionRequiresValidInternalToken() throws Exception {
        String payload = """
            {
              "source_name": "IBTrACS",
              "dataset_version": "v04r01",
              "storms": [
                {
                  "external_id": "2023005S18142",
                  "name": "HALE",
                  "basin": "SP",
                  "observations": [
                    {"timestamp_utc": "2023-01-04T18:00:00Z", "latitude": -18.2, "longitude": 142.0}
                  ]
                }
              ]
            }
            """;

        mockMvc.perform(post("/api/v1/internal/ingestion/storms")
                .contentType(MediaType.APPLICATION_JSON)
                .content(payload))
            .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/internal/ingestion/storms")
                .header("X-Internal-Token", "wrong-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(payload))
            .andExpect(status().isForbidden());
    }

    @Test
    void ingestionUpsertsIdempotentlyAndSupportsSearchAndAnalytics() throws Exception {
        String payload = """
            {
              "source_name": "IBTrACS",
              "dataset_version": "v04r01",
              "dataset_checksum_sha256": "abc123",
              "storms": [
                {
                  "external_id": "2023005S18142",
                  "name": "HALE",
                  "basin": "SP",
                  "observations": [
                    {"timestamp_utc": "2023-01-04T18:00:00Z", "latitude": -18.2, "longitude": 142.0, "wind_speed_kts": 40.0},
                    {"timestamp_utc": "2023-01-05T00:00:00Z", "latitude": -18.1, "longitude": 143.0, "wind_speed_kts": 50.0}
                  ]
                }
              ]
            }
            """;

        mockMvc.perform(post("/api/v1/internal/ingestion/storms")
                .header("X-Internal-Token", "test-ingest-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(payload))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("COMPLETED"))
            .andExpect(jsonPath("$.storms_upserted").value(1))
            .andExpect(jsonPath("$.observations_inserted").value(2))
            .andExpect(jsonPath("$.observations_updated").value(0));

        // Second identical run should update rather than duplicate
        mockMvc.perform(post("/api/v1/internal/ingestion/storms")
                .header("X-Internal-Token", "test-ingest-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(payload))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.observations_inserted").value(0))
            .andExpect(jsonPath("$.observations_updated").value(2));

        mockMvc.perform(get("/api/v1/storms").param("search", "hale").param("year", "2023"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.items[0].external_id").value("2023005S18142"));

        mockMvc.perform(get("/api/v1/analytics/overview"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total_cyclones").value(1))
            .andExpect(jsonPath("$.total_observations").value(2))
            .andExpect(jsonPath("$.cyclones_with_sufficient_observations").value(1))
            .andExpect(jsonPath("$.max_recorded_wind_kts").value(50.0));
    }

    @Test
    void camelCaseJsonDeserializesAndMissingRequiredFieldsReturnBadRequest() throws Exception {
        String camelCasePayload = """
            {
              "sourceName": "IBTrACS",
              "datasetVersion": "v04r01",
              "datasetChecksumSha256": "deadbeef",
              "metadata": {"batchIndex": 0},
              "storms": [
                {
                  "externalId": "2024001N10120",
                  "name": "CAMEL",
                  "basin": "WP",
                  "dataSource": "IBTrACS",
                  "observations": [
                    {
                      "timestampUtc": "2024-01-02T06:00:00Z",
                      "latitude": 10.5,
                      "longitude": 120.25,
                      "windSpeedKts": 55.0,
                      "centralPressureMb": 992.0,
                      "sourceRecordId": "2024001N10120:0",
                      "qualityIndicator": "BEST"
                    }
                  ]
                }
              ]
            }
            """;

        mockMvc.perform(post("/api/v1/internal/ingestion/storms")
                .header("X-Internal-Token", "test-ingest-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(camelCasePayload))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("COMPLETED"))
            .andExpect(jsonPath("$.source_name").value("IBTrACS"))
            .andExpect(jsonPath("$.dataset_version").value("v04r01"))
            .andExpect(jsonPath("$.storms_upserted").value(1))
            .andExpect(jsonPath("$.observations_inserted").value(1));

        String missingRequiredPayload = """
            {
              "datasetVersion": "v04r01",
              "storms": [
                {
                  "name": "MISSING",
                  "basin": "WP",
                  "observations": [
                    {"latitude": 10.5, "longitude": 120.25}
                  ]
                }
              ]
            }
            """;

        mockMvc.perform(post("/api/v1/internal/ingestion/storms")
                .header("X-Internal-Token", "test-ingest-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(missingRequiredPayload))
            .andExpect(status().isBadRequest());
    }
}
