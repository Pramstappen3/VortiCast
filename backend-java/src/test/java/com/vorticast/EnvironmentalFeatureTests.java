package com.vorticast;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.vorticast.client.MlServiceClient;
import com.vorticast.dto.ml.MlEnvFeatureRequest;
import com.vorticast.dto.ml.MlEnvFeatureResponse;
import com.vorticast.dto.ml.MlEnvFeatureResponse.ExtractedFeature;
import com.vorticast.entity.EnvironmentalDataset;
import com.vorticast.entity.EnvironmentalObservation;
import com.vorticast.entity.Observation;
import com.vorticast.entity.Storm;
import com.vorticast.entity.StormEnvironmentalFeature;
import com.vorticast.entity.StormEnvironmentalFeatureRun;
import com.vorticast.entity.StormEnvironmentalLink;
import com.vorticast.repository.EnvironmentalDatasetRepository;
import com.vorticast.repository.EnvironmentalIngestionRunRepository;
import com.vorticast.repository.EnvironmentalObservationRepository;
import com.vorticast.repository.ObservationRepository;
import com.vorticast.repository.PredictionExplanationRepository;
import com.vorticast.repository.PredictionRepository;
import com.vorticast.repository.StormEnvironmentalFeatureRepository;
import com.vorticast.repository.StormEnvironmentalFeatureRunRepository;
import com.vorticast.repository.StormEnvironmentalLinkRepository;
import com.vorticast.repository.StormRepository;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
    "vorticast.internal-import-token=test-feature-token"
})
@SuppressWarnings("null")
class EnvironmentalFeatureTests {

    private static final String TOKEN = "test-feature-token";

    @Autowired private MockMvc mockMvc;
    @Autowired private StormEnvironmentalFeatureRepository featureRepository;
    @Autowired private StormEnvironmentalFeatureRunRepository featureRunRepository;
    @Autowired private StormEnvironmentalLinkRepository linkRepository;
    @Autowired private EnvironmentalObservationRepository envObsRepository;
    @Autowired private EnvironmentalIngestionRunRepository envRunRepository;
    @Autowired private EnvironmentalDatasetRepository envDatasetRepository;
    @Autowired private ObservationRepository observationRepository;
    @Autowired private PredictionRepository predictionRepository;
    @Autowired private PredictionExplanationRepository explanationRepository;
    @Autowired private StormRepository stormRepository;

    @MockitoBean private MlServiceClient mlServiceClient;

    private Storm storm;
    private Observation obs1;
    private Observation obs2;
    private EnvironmentalDataset authSst;
    private EnvironmentalDataset authTchp;
    private EnvironmentalDataset synthSst;

    @BeforeEach
    void setup() {
        featureRepository.deleteAll();
        featureRunRepository.deleteAll();
        linkRepository.deleteAll();
        envObsRepository.deleteAll();
        envRunRepository.deleteAll();
        envDatasetRepository.deleteAll();
        explanationRepository.deleteAll();
        predictionRepository.deleteAll();
        observationRepository.deleteAll();
        stormRepository.deleteAll();

        storm = new Storm();
        storm.setExternalId("2023_FEAT_TEST");
        storm.setName("FEATTEST");
        storm.setBasin("WP");
        storm = stormRepository.save(storm);

        Instant t1 = Instant.parse("2023-09-10T06:00:00Z");
        Instant t2 = Instant.parse("2023-09-10T12:00:00Z");

        obs1 = new Observation();
        obs1.setStorm(storm);
        obs1.setTimestampUtc(t1);
        obs1.setLatitude(15.0);
        obs1.setLongitude(130.0);
        obs1 = observationRepository.save(obs1);

        obs2 = new Observation();
        obs2.setStorm(storm);
        obs2.setTimestampUtc(t2);
        obs2.setLatitude(15.5);
        obs2.setLongitude(129.5);
        obs2 = observationRepository.save(obs2);

        authSst = createDataset("auth-sst-2023", "SST", "NOAA_OISST", false);
        authTchp = createDataset("auth-tchp-2023", "TCHP", "NOAA_TCHP", false);
        synthSst = createDataset("synthetic-sst-2023", "SST", "SYNTHETIC", true);
    }

    private EnvironmentalDataset createDataset(String key, String type, String source, boolean synthetic) {
        EnvironmentalDataset ds = new EnvironmentalDataset();
        ds.setDatasetKey(key);
        ds.setDatasetType(type);
        ds.setDataCategory("OBSERVATIONAL");
        ds.setSourceName(source);
        ds.setSourceVersion("1.0");
        ds.setVariableName(type.toLowerCase());
        ds.setUnits("SST".equals(type) ? "degC" : "kJ/cm2");
        ds.setIsSynthetic(synthetic);
        return envDatasetRepository.save(ds);
    }

    private StormEnvironmentalLink createLink(
        Observation obs,
        EnvironmentalDataset ds,
        Double value,
        String quality,
        Instant envTime,
        boolean synthetic
    ) {
        EnvironmentalObservation eo = new EnvironmentalObservation();
        eo.setDataset(ds);
        eo.setValidTimeUtc(envTime);
        eo.setLatitude(obs.getLatitude());
        eo.setLongitude(obs.getLongitude());
        eo.setValue(value != null ? value : 25.0);
        eo.setUnits(ds.getUnits());
        eo = envObsRepository.save(eo);

        StormEnvironmentalLink link = new StormEnvironmentalLink();
        link.setStorm(storm);
        link.setStormObservation(obs);
        link.setDataset(ds);
        link.setEnvironmentalObservation(value != null ? eo : null);
        link.setDatasetType(ds.getDatasetType());
        link.setVariableName(ds.getVariableName());
        link.setMatchedValue(value);
        link.setUnits(value != null ? ds.getUnits() : null);
        link.setSpatialMethod(value != null ? "EXACT_GRID" : "NONE");
        link.setTemporalMethod(value != null ? "EXACT_TIMESTAMP" : "NONE");
        link.setMatchQuality(quality);
        link.setSpatialDistanceKm(value != null ? 0.0 : null);
        link.setTemporalOffsetHours(value != null ? 0.0 : null);
        link.setEnvValidTimeUtc(value != null ? envTime : null);
        link.setIsSynthetic(synthetic);
        return linkRepository.save(link);
    }

    @Test
    void generateFeaturesPersistsCompletePartialAndIsIdempotent() throws Exception {
        createLink(obs1, authSst, 29.1, "EXACT", obs1.getTimestampUtc(), false);
        createLink(obs1, authTchp, 78.5, "EXACT", obs1.getTimestampUtc(), false);
        createLink(obs2, authSst, 28.4, "APPROXIMATE", obs2.getTimestampUtc().minusSeconds(3600), false);
        // Synthetic link must be excluded when allow_synthetic=false
        createLink(obs2, synthSst, 33.0, "EXACT", obs2.getTimestampUtc(), true);

        when(mlServiceClient.extractEnvironmentalFeatures(any(MlEnvFeatureRequest.class))).thenAnswer(inv -> {
            MlEnvFeatureRequest req = inv.getArgument(0);
            // Verify Java excluded the synthetic link before calling Python
            assertThat(req.observations()).hasSize(2);
            assertThat(req.observations().get(1).links()).hasSize(1);
            assertThat(req.observations().get(1).links().get(0).isSynthetic()).isFalse();

            return new MlEnvFeatureResponse(
                "1.0.0", true, false, 2, 1, 1, 0, 0, 0,
                List.of(
                    new ExtractedFeature(
                        obs1.getId(), "1.0.0", true, false,
                        29.1, true, "EXACT", "EXACT_GRID", "EXACT_TIMESTAMP", 0.0, 0.0,
                        obs1.getTimestampUtc().toString(), null, authSst.getId(), "NOAA_OISST", "1.0",
                        78.5, true, "EXACT", "EXACT_GRID", "EXACT_TIMESTAMP", 0.0, 0.0,
                        obs1.getTimestampUtc().toString(), null, authTchp.getId(), "NOAA_TCHP", "1.0",
                        "COMPLETE", Map.of("source", "test")
                    ),
                    new ExtractedFeature(
                        obs2.getId(), "1.0.0", true, false,
                        28.4, true, "APPROXIMATE", "NEAREST_NEIGHBOR", "NEAREST_TIMESTAMP", 15.0, -1.0,
                        obs2.getTimestampUtc().minusSeconds(3600).toString(), null, authSst.getId(), "NOAA_OISST", "1.0",
                        null, false, "UNAVAILABLE", "NONE", "NONE", null, null,
                        null, null, null, null, null,
                        "PARTIAL", Map.of("source", "test")
                    )
                )
            );
        });

        // First generation -> 2 inserted
        mockMvc.perform(post("/api/v1/internal/storms/" + storm.getId() + "/environmental-features/generate")
                .header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("COMPLETED"))
            .andExpect(jsonPath("$.features_inserted").value(2))
            .andExpect(jsonPath("$.features_updated").value(0))
            .andExpect(jsonPath("$.complete_count").value(1))
            .andExpect(jsonPath("$.partial_count").value(1));

        // Repeat generation -> idempotent (0 inserted, 2 updated, still 2 rows)
        mockMvc.perform(post("/api/v1/internal/storms/" + storm.getId() + "/environmental-features/generate")
                .header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.features_inserted").value(0))
            .andExpect(jsonPath("$.features_updated").value(2));

        assertThat(featureRepository.findByStormId(storm.getId())).hasSize(2);

        // Public GET returns features with NULL for missing TCHP (never 0.0)
        mockMvc.perform(get("/api/v1/storms/" + storm.getId() + "/environmental-features"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(2))
            .andExpect(jsonPath("$.items[0].feature_completeness").value("COMPLETE"))
            .andExpect(jsonPath("$.items[0].sst_c").value(29.1))
            .andExpect(jsonPath("$.items[1].feature_completeness").value("PARTIAL"))
            .andExpect(jsonPath("$.items[1].tchp_kj_cm2").value(Matchers.nullValue()));
    }

    @Test
    void historicalAsOfFiltersFutureLinksAndRollbackPreservesFailedAudit() throws Exception {
        // Future link (+2h) must be filtered out by Java in historical_as_of_mode=true
        createLink(obs1, authSst, 30.5, "EXACT", obs1.getTimestampUtc().plusSeconds(7200), false);

        when(mlServiceClient.extractEnvironmentalFeatures(any(MlEnvFeatureRequest.class))).thenAnswer(inv -> {
            MlEnvFeatureRequest req = inv.getArgument(0);
            assertThat(req.historicalAsOfMode()).isTrue();
            assertThat(req.observations().get(0).links()).isEmpty();
            // Simulate Python returning an invalid future timestamp -> PersistenceService must roll back & mark FAILED!
            return new MlEnvFeatureResponse(
                "1.0.0", true, false, 2, 0, 1, 1, 0, 0,
                List.of(
                    new ExtractedFeature(
                        obs1.getId(), "1.0.0", true, false,
                        30.5, true, "EXACT", "EXACT_GRID", "NEAREST_TIMESTAMP", 0.0, 2.0,
                        obs1.getTimestampUtc().plusSeconds(7200).toString(), null, authSst.getId(), "NOAA_OISST", "1.0",
                        null, false, "UNAVAILABLE", "NONE", "NONE", null, null,
                        null, null, null, null, null,
                        "PARTIAL", Map.of()
                    )
                )
            );
        });

        mockMvc.perform(post("/api/v1/internal/storms/" + storm.getId() + "/environmental-features/generate")
                .header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"historical_as_of_mode\":true}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error").value("INVALID_REQUEST"));

        // Transaction rolled back: 0 features persisted
        assertThat(featureRepository.findByStormId(storm.getId())).isEmpty();

        // Audit record preserved with FAILED status
        List<StormEnvironmentalFeatureRun> runs = featureRunRepository.findAll();
        assertThat(runs).hasSize(1);
        assertThat(runs.get(0).getStatus()).isEqualTo("FAILED");
        assertThat(runs.get(0).getErrorSummary()).contains("future SST timestamp");
    }

    @Test
    void syntheticIsolationAuthAndInvalidStormChecks() throws Exception {
        // Auth checks
        mockMvc.perform(post("/api/v1/internal/storms/" + storm.getId() + "/environmental-features/generate"))
            .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/internal/storms/" + storm.getId() + "/environmental-features/generate")
                .header("X-Internal-Token", "bad"))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/internal/storms/" + storm.getId() + "/environmental-features/runs"))
            .andExpect(status().isUnauthorized());

        // Invalid storm
        mockMvc.perform(get("/api/v1/storms/999999/environmental-features"))
            .andExpect(status().isNotFound());

        // Persist synthetic feature with allow_synthetic=true -> public GET must still exclude it
        when(mlServiceClient.extractEnvironmentalFeatures(any())).thenReturn(
            new MlEnvFeatureResponse(
                "1.0.0", true, true, 1, 0, 1, 0, 0, 0,
                List.of(
                    new ExtractedFeature(
                        obs1.getId(), "1.0.0", true, true,
                        29.5, true, "EXACT", "EXACT_GRID", "EXACT_TIMESTAMP", 0.0, 0.0,
                        obs1.getTimestampUtc().toString(), null, synthSst.getId(), "SYNTHETIC", "1.0",
                        null, false, "UNAVAILABLE", "NONE", "NONE", null, null,
                        null, null, null, null, null,
                        "PARTIAL", Map.of("synthetic", true)
                    )
                )
            )
        );

        mockMvc.perform(post("/api/v1/internal/storms/" + storm.getId() + "/environmental-features/generate")
                .header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"allow_synthetic\":true}"))
            .andExpect(status().isOk());

        List<StormEnvironmentalFeature> all = featureRepository.findByStormId(storm.getId());
        assertThat(all).hasSize(1);
        assertThat(all.get(0).getIsSynthetic()).isTrue();

        // Public GET must NOT expose synthetic features
        mockMvc.perform(get("/api/v1/storms/" + storm.getId() + "/environmental-features"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(0))
            .andExpect(jsonPath("$.items").isEmpty());
    }
}
