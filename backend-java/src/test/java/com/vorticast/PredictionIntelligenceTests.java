package com.vorticast;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.vorticast.client.MlServiceClient;
import com.vorticast.dto.ml.MlPredictResponse;
import com.vorticast.dto.response.PredictionComparisonResponse;
import com.vorticast.dto.response.PredictionIntelligenceDto;
import com.vorticast.entity.Observation;
import com.vorticast.entity.Prediction;
import com.vorticast.entity.Storm;
import com.vorticast.repository.ObservationRepository;
import com.vorticast.repository.PredictionExplanationRepository;
import com.vorticast.repository.PredictionRepository;
import com.vorticast.repository.StormRepository;
import com.vorticast.service.PredictionComparisonService;
import com.vorticast.service.PredictionIntelligenceService;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@SuppressWarnings("null")
class PredictionIntelligenceTests {

    @Autowired private MockMvc mockMvc;
    @Autowired private PredictionIntelligenceService intelligenceService;
    @Autowired private PredictionComparisonService comparisonService;
    @Autowired private StormRepository stormRepository;
    @Autowired private ObservationRepository observationRepository;
    @Autowired private PredictionRepository predictionRepository;
    @Autowired private PredictionExplanationRepository explanationRepository;

    @MockitoBean private MlServiceClient mlServiceClient;

    private Storm storm;

    @BeforeEach
    void setup() {
        explanationRepository.deleteAll();
        predictionRepository.deleteAll();
        observationRepository.deleteAll();
        stormRepository.deleteAll();

        storm = new Storm();
        storm.setExternalId("2023_INTEL_TEST");
        storm.setName("INTEL");
        storm.setBasin("EP");
        storm = stormRepository.save(storm);
    }

    private Observation obs(Instant time, double lat, double lon, Double wind, Double pres) {
        Observation o = new Observation();
        o.setStorm(storm);
        o.setTimestampUtc(time);
        o.setLatitude(lat);
        o.setLongitude(lon);
        o.setWindSpeedKts(wind);
        o.setCentralPressureMb(pres);
        return observationRepository.save(o);
    }

    @Test
    void forecastWithoutARecentWindReadingIsNotRatedHigh() {
        Instant t0 = Instant.parse("2023-10-01T00:00:00Z");
        List<Observation> observations = new java.util.ArrayList<>();
        observations.add(obs(t0, 15.0, -100.0, 50.0, 995.0));
        for (int h = 18; h <= 36; h += 6) {
            observations.add(obs(t0.plusSeconds(h * 3600L), 15.0 + h / 10.0, -100.0, null, 995.0));
        }

        PredictionIntelligenceDto noRecentWind = intelligenceService.assess(
            observations, t0.plusSeconds(36 * 3600), 24, "Track", "2.0.0", "Int", "2.0.0", "snap", storm.getId());
        assertThat(noRecentWind.reliabilityTier()).isNotEqualTo("HIGH");
        assertThat(noRecentWind.warnings()).anyMatch(w -> "NO_RECENT_WIND_READING".equals(w.code()));

        PredictionIntelligenceDto recentWind = intelligenceService.assess(
            observations.subList(0, 3), t0.plusSeconds(24 * 3600), 24, "Track", "2.0.0", "Int", "2.0.0", "snap", storm.getId());
        assertThat(recentWind.warnings()).noneMatch(w -> "NO_RECENT_WIND_READING".equals(w.code()));
    }

    @Test
    void reliabilityBoundariesMissingStaleInvalidAndReproducibility() {
        Instant t0 = Instant.parse("2023-10-01T00:00:00Z");

        // 1. Insufficient history (<2 obs) -> LOW reliability, INSUFFICIENT_HISTORY
        Observation single = obs(t0, 15.0, -100.0, 50.0, 995.0);
        PredictionIntelligenceDto insufficient = intelligenceService.assess(
            List.of(single), t0, 24, "Track", "1.0.0", "Int", "1.0.0", "snap1", storm.getId()
        );
        assertThat(insufficient.reliabilityTier()).isEqualTo("LOW");
        assertThat(insufficient.reliabilityBasis()).isEqualTo("HEURISTIC_NON_CALIBRATED");
        assertThat(insufficient.inputQualityStatus()).isEqualTo("INSUFFICIENT");
        assertThat(insufficient.warnings()).anyMatch(w -> "INSUFFICIENT_HISTORY".equals(w.code()));

        // 2. Clean 4-obs history at 6h cadence, 24h horizon -> HIGH reliability, GOOD quality
        List<Observation> clean = List.of(
            single,
            obs(t0.plusSeconds(6 * 3600), 15.4, -100.4, 55.0, 990.0),
            obs(t0.plusSeconds(12 * 3600), 15.8, -100.8, 60.0, 986.0),
            obs(t0.plusSeconds(18 * 3600), 16.2, -101.2, 65.0, 982.0)
        );
        PredictionIntelligenceDto high1 = intelligenceService.assess(
            clean, t0.plusSeconds(18 * 3600), 24, "Track", "1.0.0", "Int", "1.0.0", "snap4", storm.getId()
        );
        PredictionIntelligenceDto high2 = intelligenceService.assess(
            clean, t0.plusSeconds(18 * 3600), 24, "Track", "1.0.0", "Int", "1.0.0", "snap4", storm.getId()
        );
        assertThat(high1.reliabilityTier()).isEqualTo("HIGH");
        assertThat(high1.inputQualityStatus()).isEqualTo("GOOD");
        assertThat(high1.warnings()).isEmpty();
        // Deterministic reproducibility
        assertThat(high1).isEqualTo(high2);

        // 3. Stale gap (>24h) + missing measurements + invalid measurement + incomplete provenance -> LOW
        Observation staleInvalid = new Observation();
        staleInvalid.setStorm(storm);
        staleInvalid.setTimestampUtc(t0.plusSeconds(60 * 3600)); // 42h gap!
        staleInvalid.setLatitude(17.0);
        staleInvalid.setLongitude(-102.0);
        staleInvalid.setWindSpeedKts(null);
        staleInvalid.setCentralPressureMb(-10.0); // invalid pressure

        PredictionIntelligenceDto degraded = intelligenceService.assess(
            List.of(single, staleInvalid), t0.plusSeconds(60 * 3600), 72,
            "Track", "1.0.0", null, null, "", storm.getId()
        );
        assertThat(degraded.reliabilityTier()).isEqualTo("LOW");
        assertThat(degraded.isStaleInput()).isTrue();
        assertThat(degraded.missingWindCount()).isEqualTo(1);
        assertThat(degraded.invalidMeasurementCount()).isEqualTo(1);
        assertThat(degraded.provenance().provenanceComplete()).isFalse();
        assertThat(degraded.warnings()).extracting(w -> w.code())
            .contains(
                "LIMITED_OBSERVATION_HISTORY",
                "MISSING_INPUT_MEASUREMENTS",
                "INVALID_INPUT_MEASUREMENTS",
                "STALE_INPUT_OBSERVATIONS",
                "EXTENDED_FORECAST_HORIZON",
                "INCOMPLETE_PROVENANCE"
            );
    }

    @Test
    void detectsUnusualTrackIntensityShiftsAndIndependentModelVersionChanges() {
        Instant t0 = Instant.parse("2023-10-02T00:00:00Z");

        Prediction prev = new Prediction();
        prev.setStorm(storm);
        prev.setIssuedAtUtc(t0);
        prev.setValidAtUtc(t0.plusSeconds(24 * 3600));
        prev.setForecastHorizonHours(24);
        prev.setPredictedLatitude(15.0);
        prev.setPredictedLongitude(-100.0);
        prev.setPredictedWindSpeedKts(60.0);
        prev.setModelName("TrackModel");
        prev.setModelVersion("1.0.0");
        prev.setIntensityModelName("IntensityModel");
        prev.setIntensityModelVersion("1.0.0");
        prev.setInputSnapshotId("snap_1");
        prev = predictionRepository.save(prev);

        // Shift > 150km, wind +25 kts, and ONLY intensity model version changed (1.0.0 -> 2.0.0)
        Prediction curr = new Prediction();
        curr.setStorm(storm);
        curr.setIssuedAtUtc(t0.plusSeconds(6 * 3600));
        curr.setValidAtUtc(t0.plusSeconds(30 * 3600));
        curr.setForecastHorizonHours(24);
        curr.setPredictedLatitude(17.5); // ~278 km shift
        curr.setPredictedLongitude(-100.0);
        curr.setPredictedWindSpeedKts(85.0);
        curr.setModelName("TrackModel");
        curr.setModelVersion("1.0.0");
        curr.setIntensityModelName("IntensityModel");
        curr.setIntensityModelVersion("2.0.0");
        curr.setInputSnapshotId("snap_2");
        curr = predictionRepository.save(curr);

        PredictionComparisonResponse comp = comparisonService.comparePredictions(curr, prev);
        assertThat(comp.reasonCodes()).contains(
            "TRACK_SHIFT",
            "UNUSUAL_TRACK_SHIFT",
            "INTENSITY_CHANGE",
            "UNUSUAL_INTENSITY_SHIFT",
            "INPUT_SNAPSHOT_CHANGED",
            "INTENSITY_MODEL_VERSION_CHANGED"
        );
        assertThat(comp.reasonCodes()).doesNotContain("TRACK_MODEL_VERSION_CHANGED");
    }

    @Test
    void predictionEndpointsIncludeIntelligenceAndPreserveHistoryCompatibility() throws Exception {
        Instant t0 = Instant.parse("2023-10-03T00:00:00Z");
        obs(t0, 14.0, -98.0, 50.0, 995.0);
        obs(t0.plusSeconds(6 * 3600), 14.5, -98.5, null, 990.0); // missing wind triggers warning

        when(mlServiceClient.predict(any())).thenReturn(new MlPredictResponse(
            15.6, -99.8, 62.0, "knots", 24,
            "BaselineRidgeTrackModel", "1.0.0",
            "BaselineRidgeIntensityModel", "1.0.0",
            Map.of("curr_lat", 14.5), null, null
        ));

        mockMvc.perform(post("/api/v1/predictions")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"storm_id\":" + storm.getId() + ",\"forecast_horizon_hours\":24}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.intelligence.reliability_tier").value("MODERATE"))
            .andExpect(jsonPath("$.intelligence.reliability_basis").value("HEURISTIC_NON_CALIBRATED"))
            .andExpect(jsonPath("$.intelligence.input_quality_status").value("DEGRADED"))
            .andExpect(jsonPath("$.intelligence.missing_wind_count").value(1))
            .andExpect(jsonPath("$.intelligence.provenance.environmental_features_used").value(false));

        mockMvc.perform(get("/api/v1/storms/" + storm.getId() + "/predictions/history"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.items[0].intelligence.reliability_tier").value("MODERATE"));
    }
}
