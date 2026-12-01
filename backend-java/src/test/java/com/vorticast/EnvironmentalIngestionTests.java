package com.vorticast;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.vorticast.entity.EnvironmentalIngestionRun;
import com.vorticast.entity.Storm;
import com.vorticast.repository.EnvironmentalDatasetRepository;
import com.vorticast.repository.EnvironmentalIngestionRunRepository;
import com.vorticast.repository.EnvironmentalObservationRepository;
import com.vorticast.repository.ObservationRepository;
import com.vorticast.repository.PredictionExplanationRepository;
import com.vorticast.repository.PredictionRepository;
import com.vorticast.repository.StormRepository;
import java.util.List;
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
    "vorticast.internal-import-token=test-env-token"
})
@SuppressWarnings("null")
class EnvironmentalIngestionTests {

    @Autowired private MockMvc mockMvc;
    @Autowired private EnvironmentalObservationRepository envObservationRepository;
    @Autowired private EnvironmentalIngestionRunRepository envRunRepository;
    @Autowired private EnvironmentalDatasetRepository envDatasetRepository;
    @Autowired private StormRepository stormRepository;
    @Autowired private ObservationRepository observationRepository;
    @Autowired private PredictionRepository predictionRepository;
    @Autowired private PredictionExplanationRepository explanationRepository;

    @BeforeEach
    void setup() {
        envObservationRepository.deleteAll();
        envRunRepository.deleteAll();
        envDatasetRepository.deleteAll();
        explanationRepository.deleteAll();
        predictionRepository.deleteAll();
        observationRepository.deleteAll();
        stormRepository.deleteAll();

        Storm storm = new Storm();
        storm.setExternalId("2023036S12117");
        storm.setName("FREDDY");
        storm.setBasin("SI");
        stormRepository.save(storm);
    }

    @Test
    void environmentalIngestRequiresInternalToken() throws Exception {
        String payload = """
            {
              "dataset_key": "noaa-oisst-v2.1-2023-02",
              "dataset_type": "SST",
              "data_category": "OBSERVATIONAL",
              "source_name": "NOAA_OISST",
              "variable_name": "sst",
              "units": "degC",
              "observations": []
            }
            """;

        mockMvc.perform(post("/api/v1/internal/environmental/ingest")
                .contentType(MediaType.APPLICATION_JSON)
                .content(payload))
            .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/internal/environmental/ingest")
                .header("X-Internal-Token", "bad-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(payload))
            .andExpect(status().isForbidden());
    }

    @Test
    void immutableMetadataConflictReturns409AndPersistsFailedAuditOnRollback() throws Exception {
        String realSstPayload = """
            {
              "dataset_key": "noaa-oisst-v2.1-2023",
              "dataset_type": "SST",
              "data_category": "OBSERVATIONAL",
              "source_name": "NOAA_OISST",
              "source_version": "v2.1",
              "variable_name": "sst",
              "units": "degC",
              "is_synthetic": false,
              "observations": [
                {
                  "storm_external_id": "2023036S12117",
                  "valid_time_utc": "2023-02-06T00:00:00Z",
                  "latitude": -14.5,
                  "longitude": 110.25,
                  "value": 28.4
                }
              ]
            }
            """;

        mockMvc.perform(post("/api/v1/internal/environmental/ingest")
                .header("X-Internal-Token", "test-env-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(realSstPayload))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.records_inserted").value(1));

        // Attempt to convert real dataset into synthetic -> 409 CONFLICT
        String convertToSynthetic = """
            {
              "dataset_key": "noaa-oisst-v2.1-2023",
              "dataset_type": "SST",
              "data_category": "OBSERVATIONAL",
              "source_name": "NOAA_OISST",
              "variable_name": "sst",
              "units": "degC",
              "is_synthetic": true,
              "observations": [
                {
                  "valid_time_utc": "2023-02-07T00:00:00Z",
                  "latitude": -15.0,
                  "longitude": 111.0,
                  "value": 29.0
                }
              ]
            }
            """;

        mockMvc.perform(post("/api/v1/internal/environmental/ingest")
                .header("X-Internal-Token", "test-env-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(convertToSynthetic))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.error").value("METADATA_CONFLICT"));

        // Attempt to reclassify SST dataset as TCHP -> 409 CONFLICT
        String reclassifyAsTchp = """
            {
              "dataset_key": "noaa-oisst-v2.1-2023",
              "dataset_type": "TCHP",
              "data_category": "OBSERVATIONAL",
              "source_name": "NOAA_OISST",
              "variable_name": "sst",
              "units": "kJ/cm2",
              "is_synthetic": false,
              "observations": []
            }
            """;

        mockMvc.perform(post("/api/v1/internal/environmental/ingest")
                .header("X-Internal-Token", "test-env-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(reclassifyAsTchp))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.error").value("METADATA_CONFLICT"));

        // Verify original dataset & observation count untouched and FAILED audit records persisted
        assertThat(envObservationRepository.count()).isEqualTo(1);
        List<EnvironmentalIngestionRun> runs = envRunRepository.findAll();
        assertThat(runs).hasSize(3);
        assertThat(runs.stream().filter(r -> "FAILED".equals(r.getStatus())).count()).isEqualTo(2);
    }

    @Test
    void scientificValidationRejectsBadUnitsCoverageAndOutOfBoundsValues() throws Exception {
        String badUnits = """
            {
              "dataset_key": "bad-sst-units",
              "dataset_type": "SST",
              "data_category": "OBSERVATIONAL",
              "source_name": "NOAA_OISST",
              "variable_name": "sst",
              "units": "fahrenheit",
              "observations": []
            }
            """;

        mockMvc.perform(post("/api/v1/internal/environmental/ingest")
                .header("X-Internal-Token", "test-env-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(badUnits))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error").value("INVALID_REQUEST"));

        String badCoverage = """
            {
              "dataset_key": "bad-coverage",
              "dataset_type": "TCHP",
              "data_category": "REANALYSIS",
              "source_name": "NOAA_AOML",
              "variable_name": "tchp",
              "units": "kJ/cm2",
              "coverage_start_utc": "2023-03-01T00:00:00Z",
              "coverage_end_utc": "2023-02-01T00:00:00Z",
              "observations": []
            }
            """;

        mockMvc.perform(post("/api/v1/internal/environmental/ingest")
                .header("X-Internal-Token", "test-env-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(badCoverage))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error").value("INVALID_REQUEST"));

        // Out-of-bounds physical values (SST = 99.0 degC) and unknown storm_external_id handling
        String mixedPayload = """
            {
              "dataset_key": "synthetic-sst-check",
              "dataset_type": "SST",
              "data_category": "FORECAST",
              "source_name": "SYNTHETIC_TEST",
              "variable_name": "sst",
              "units": "degC",
              "is_synthetic": true,
              "observations": [
                {
                  "storm_external_id": "UNKNOWN_STORM_999",
                  "valid_time_utc": "2023-02-06T00:00:00Z",
                  "latitude": -14.5,
                  "longitude": 110.25,
                  "value": 27.8
                },
                {
                  "valid_time_utc": "2023-02-06T06:00:00Z",
                  "latitude": -15.0,
                  "longitude": 110.5,
                  "value": 99.0
                }
              ]
            }
            """;

        mockMvc.perform(post("/api/v1/internal/environmental/ingest")
                .header("X-Internal-Token", "test-env-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(mixedPayload))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.records_inserted").value(1))
            .andExpect(jsonPath("$.records_rejected").value(1));

        mockMvc.perform(get("/api/v1/environmental/datasets/synthetic-sst-check/observations"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.items[0].quality_flag").value("STORM_UNLINKED"));
    }

    @Test
    void syntheticFilteringAndPaginatedRunsTotalWorkCorrectly() throws Exception {
        String realPayload = """
            {
              "dataset_key": "real-tchp-2023",
              "dataset_type": "TCHP",
              "data_category": "OBSERVATIONAL",
              "source_name": "NOAA_AOML",
              "variable_name": "tchp",
              "units": "kJ/cm2",
              "is_synthetic": false,
              "observations": []
            }
            """;
        String synthPayload = """
            {
              "dataset_key": "synth-tchp-2023",
              "dataset_type": "TCHP",
              "data_category": "OBSERVATIONAL",
              "source_name": "SYNTHETIC",
              "variable_name": "tchp",
              "units": "kJ/cm2",
              "is_synthetic": true,
              "observations": []
            }
            """;

        mockMvc.perform(post("/api/v1/internal/environmental/ingest")
                .header("X-Internal-Token", "test-env-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(realPayload))
            .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/internal/environmental/ingest")
                .header("X-Internal-Token", "test-env-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(synthPayload))
            .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/environmental/datasets").param("is_synthetic", "true"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.items[0].dataset_key").value("synth-tchp-2023"));

        mockMvc.perform(get("/api/v1/environmental/datasets").param("is_synthetic", "false"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.items[0].dataset_key").value("real-tchp-2023"));

        // Page size 1 should still report total = 2
        mockMvc.perform(get("/api/v1/internal/environmental/runs")
                .header("X-Internal-Token", "test-env-token")
                .param("page", "0")
                .param("size", "1"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(2))
            .andExpect(jsonPath("$.items.length()").value(1));
    }
}
