package com.vorticast;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.vorticast.client.MlServiceClient;
import com.vorticast.repository.ModelEvaluationRepository;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = "vorticast.internal-import-token=test-import-secret")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@SuppressWarnings("null")
class ModelPerformanceTests {

    private static final String TEST_TOKEN = "test-import-secret";

    @Autowired private MockMvc mockMvc;
    @Autowired private ModelEvaluationRepository repository;
    @MockitoBean private MlServiceClient mlServiceClient;

    private static final String VALID_REPORT_JSON = """
        {
          "evaluation_id": "eval-test-001",
          "evaluated_at_utc": "2026-11-29T10:00:00Z",
          "model_name": "BaselineRidgeTrackModel",
          "model_version": "1.0.0",
          "dataset_name": "synthetic_test_fixture",
          "dataset_split": "test",
          "evaluation_method": "storm_aware_chronological_holdout",
          "forecast_horizon_hours": 24,
          "track_sample_count": 12,
          "intensity_sample_count": 0,
          "track_metrics": {
            "mean_error_km": 45.2,
            "median_error_km": 41.0,
            "max_error_km": 92.5,
            "latitude_mae_deg": 0.31,
            "longitude_mae_deg": 0.28
          },
          "intensity_metrics": {
            "wind_mae_kts": null,
            "wind_rmse_kts": null
          },
          "limitations": ["Synthetic test fixture."]
        }
        """;

    @BeforeEach
    void setup() {
        repository.deleteAll();
    }

    @Test
    void emptyDatabaseReturnsUnavailableWithoutFabricatedMetrics() throws Exception {
        mockMvc.perform(get("/api/v1/models/performance/latest"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.available").value(false));
    }

    @Test
    void importLatestHistoryAndDuplicatePrevention() throws Exception {
        mockMvc.perform(post("/api/v1/models/performance/import")
                .header("X-Internal-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(VALID_REPORT_JSON))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.evaluation_id").value("eval-test-001"))
            .andExpect(jsonPath("$.track_sample_count").value(12))
            .andExpect(jsonPath("$.intensity_metrics.wind_mae_kts").value(Matchers.nullValue()));

        mockMvc.perform(get("/api/v1/models/performance/latest"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.model_name").value("BaselineRidgeTrackModel"))
            .andExpect(jsonPath("$.track_metrics.mean_error_km").value(45.2));

        mockMvc.perform(get("/api/v1/models/performance/history").param("model_name", "BaselineRidgeTrackModel"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.items[0].evaluation_id").value("eval-test-001"));

        mockMvc.perform(post("/api/v1/models/performance/import")
                .header("X-Internal-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(VALID_REPORT_JSON))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.error").value("DUPLICATE_EVALUATION"));
    }

    @Test
    void rejectsMalformedOrIncompleteReport() throws Exception {
        mockMvc.perform(post("/api/v1/models/performance/import")
                .header("X-Internal-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"model_name\": \"MissingFields\"}"))
            .andExpect(status().isBadRequest());
    }
}

