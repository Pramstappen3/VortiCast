package com.vorticast;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.vorticast.controller.ModelPerformanceController;
import com.vorticast.dto.response.ModelEvaluationReportDto;
import com.vorticast.service.ModelEvaluationService;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@SuppressWarnings("null")
class ModelPerformanceSecurityTests {

    private static final String VALID_JSON = """
        {
          "evaluation_id": "eval-sec-001",
          "evaluated_at_utc": "2026-11-29T10:00:00Z",
          "model_name": "BaselineRidgeTrackModel",
          "model_version": "1.0.0",
          "dataset_name": "synthetic_sec_fixture",
          "dataset_split": "test",
          "evaluation_method": "storm_aware_chronological_holdout",
          "forecast_horizon_hours": 24,
          "track_sample_count": 5,
          "intensity_sample_count": 5,
          "track_metrics": {"mean_error_km": 10.0, "median_error_km": 10.0, "max_error_km": 10.0, "latitude_mae_deg": 0.1, "longitude_mae_deg": 0.1},
          "intensity_metrics": {"wind_mae_kts": 1.0, "wind_rmse_kts": 1.0},
          "limitations": ["Synthetic test."]
        }
        """;

    private static class SpyEvaluationService extends ModelEvaluationService {
        final AtomicBoolean importCalled = new AtomicBoolean(false);

        SpyEvaluationService() {
            super(null);
        }

        @Override
        public ModelEvaluationReportDto importEvaluation(ModelEvaluationReportDto dto) {
            importCalled.set(true);
            return dto;
        }
    }

    private MockMvc buildMvc(ModelEvaluationService service, String token) {
        ObjectMapper mapper = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE);
        return MockMvcBuilders.standaloneSetup(new ModelPerformanceController(service, token))
            .setMessageConverters(new MappingJackson2HttpMessageConverter(mapper))
            .build();
    }

    @Test
    void returns503WhenTokenUnsetOrBlankAndNeverCallsService() throws Exception {
        for (String configuredToken : new String[]{null, "", "   "}) {
            SpyEvaluationService service = new SpyEvaluationService();
            MockMvc mvc = buildMvc(service, configuredToken);

            mvc.perform(post("/api/v1/models/performance/import")
                    .header("X-Internal-Token", "any-token")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(VALID_JSON))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error").value("IMPORT_DISABLED"));

            assertThat(service.importCalled.get()).isFalse();
        }
    }

    @Test
    void returns401WhenHeaderMissingOrBlankAndNeverCallsService() throws Exception {
        SpyEvaluationService service = new SpyEvaluationService();
        MockMvc mvc = buildMvc(service, "secret-token");

        mvc.perform(post("/api/v1/models/performance/import")
                .contentType(MediaType.APPLICATION_JSON)
                .content(VALID_JSON))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error").value("UNAUTHORIZED"));

        mvc.perform(post("/api/v1/models/performance/import")
                .header("X-Internal-Token", "   ")
                .contentType(MediaType.APPLICATION_JSON)
                .content(VALID_JSON))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error").value("UNAUTHORIZED"));

        assertThat(service.importCalled.get()).isFalse();
    }

    @Test
    void returns403WhenTokenInvalidAndNeverCallsService() throws Exception {
        SpyEvaluationService service = new SpyEvaluationService();
        MockMvc mvc = buildMvc(service, "secret-token");

        mvc.perform(post("/api/v1/models/performance/import")
                .header("X-Internal-Token", "wrong-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(VALID_JSON))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.error").value("FORBIDDEN"));

        assertThat(service.importCalled.get()).isFalse();
    }
}
