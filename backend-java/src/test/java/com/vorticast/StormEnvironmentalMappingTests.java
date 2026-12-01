package com.vorticast;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.vorticast.entity.EnvironmentalDataset;
import com.vorticast.entity.EnvironmentalObservation;
import com.vorticast.entity.Observation;
import com.vorticast.entity.Storm;
import com.vorticast.entity.StormEnvironmentalLink;
import com.vorticast.repository.EnvironmentalDatasetRepository;
import com.vorticast.repository.EnvironmentalIngestionRunRepository;
import com.vorticast.repository.EnvironmentalObservationRepository;
import com.vorticast.repository.ObservationRepository;
import com.vorticast.repository.PredictionExplanationRepository;
import com.vorticast.repository.PredictionRepository;
import com.vorticast.repository.StormEnvironmentalLinkRepository;
import com.vorticast.repository.StormRepository;
import java.time.Instant;
import java.util.List;
import org.hamcrest.Matchers;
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
    "vorticast.internal-import-token=test-mapping-token"
})
@SuppressWarnings("null")
class StormEnvironmentalMappingTests {

    private static final String TOKEN = "test-mapping-token";

    @Autowired private MockMvc mockMvc;
    @Autowired private StormEnvironmentalLinkRepository linkRepository;
    @Autowired private EnvironmentalObservationRepository envObsRepository;
    @Autowired private EnvironmentalIngestionRunRepository envRunRepository;
    @Autowired private EnvironmentalDatasetRepository envDatasetRepository;
    @Autowired private ObservationRepository observationRepository;
    @Autowired private PredictionRepository predictionRepository;
    @Autowired private PredictionExplanationRepository explanationRepository;
    @Autowired private StormRepository stormRepository;

    private Storm storm;
    private EnvironmentalDataset realSstDataset;
    private EnvironmentalDataset syntheticSstDataset;

    @BeforeEach
    void setup() {
        linkRepository.deleteAll();
        envObsRepository.deleteAll();
        envRunRepository.deleteAll();
        envDatasetRepository.deleteAll();
        explanationRepository.deleteAll();
        predictionRepository.deleteAll();
        observationRepository.deleteAll();
        stormRepository.deleteAll();

        storm = new Storm();
        storm.setExternalId("2023_MAP_TEST");
        storm.setName("MAPTEST");
        storm.setBasin("WP");
        storm = stormRepository.save(storm);

        realSstDataset = new EnvironmentalDataset();
        realSstDataset.setDatasetKey("test-auth-sst-grid");
        realSstDataset.setDatasetType("SST");
        realSstDataset.setDataCategory("OBSERVATIONAL");
        realSstDataset.setSourceName("TEST_GRID");
        realSstDataset.setSourceVersion("1.0");
        realSstDataset.setVariableName("sst");
        realSstDataset.setUnits("degC");
        realSstDataset.setIsSynthetic(false);
        realSstDataset = envDatasetRepository.save(realSstDataset);

        syntheticSstDataset = new EnvironmentalDataset();
        syntheticSstDataset.setDatasetKey("synthetic-sst-fixture");
        syntheticSstDataset.setDatasetType("SST");
        syntheticSstDataset.setDataCategory("OBSERVATIONAL");
        syntheticSstDataset.setSourceName("SYNTHETIC");
        syntheticSstDataset.setVariableName("sst");
        syntheticSstDataset.setUnits("degC");
        syntheticSstDataset.setIsSynthetic(true);
        syntheticSstDataset = envDatasetRepository.save(syntheticSstDataset);
    }

    private Observation addStormObs(Instant time, double lat, double lon) {
        Observation o = new Observation();
        o.setStorm(storm);
        o.setTimestampUtc(time);
        o.setLatitude(lat);
        o.setLongitude(lon);
        return observationRepository.save(o);
    }

    private EnvironmentalObservation addEnvObs(
        EnvironmentalDataset ds,
        Instant time,
        double lat,
        double lon,
        double value
    ) {
        EnvironmentalObservation eo = new EnvironmentalObservation();
        eo.setDataset(ds);
        eo.setValidTimeUtc(time);
        eo.setLatitude(lat);
        eo.setLongitude(lon);
        eo.setValue(value);
        eo.setUnits(ds.getUnits());
        return envObsRepository.save(eo);
    }

    @Test
    void exactGridAndTimestampMatchingProducesExactQuality() throws Exception {
        Instant t = Instant.parse("2023-09-01T12:00:00Z");
        addStormObs(t, 15.0, 130.0);
        addEnvObs(realSstDataset, t, 15.0, 130.0, 29.25);

        mockMvc.perform(post("/api/v1/internal/storms/" + storm.getId() + "/environmental-links/generate")
                .header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"dataset_keys\":[\"test-auth-sst-grid\"]}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.links_created").value(1))
            .andExpect(jsonPath("$.quality_breakdown.EXACT").value(1));

        mockMvc.perform(get("/api/v1/storms/" + storm.getId() + "/environmental-links"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.items[0].matched_value").value(29.25))
            .andExpect(jsonPath("$.items[0].spatial_method").value("EXACT_GRID"))
            .andExpect(jsonPath("$.items[0].temporal_method").value("EXACT_TIMESTAMP"))
            .andExpect(jsonPath("$.items[0].match_quality").value("EXACT"))
            .andExpect(jsonPath("$.items[0].spatial_distance_km").value(0.0))
            .andExpect(jsonPath("$.items[0].temporal_offset_hours").value(0.0));
    }

    @Test
    void bilinearInterpolationAndMissingCornerFallback() throws Exception {
        Instant t1 = Instant.parse("2023-09-02T00:00:00Z");
        Instant t2 = Instant.parse("2023-09-02T06:00:00Z");
        // Center of 4 corners: (10.0..10.25, 120.0..120.25) -> midpoint (10.125, 120.125)
        addStormObs(t1, 10.125, 120.125);
        addEnvObs(realSstDataset, t1, 10.0, 120.0, 28.0);
        addEnvObs(realSstDataset, t1, 10.0, 120.25, 29.0);
        addEnvObs(realSstDataset, t1, 10.25, 120.0, 29.0);
        addEnvObs(realSstDataset, t1, 10.25, 120.25, 30.0);

        // Missing 4th corner at t2 -> must fall back to NEAREST_NEIGHBOR, never zero-fill corner
        addStormObs(t2, 20.05, 140.05);
        addEnvObs(realSstDataset, t2, 20.0, 140.0, 27.5);
        addEnvObs(realSstDataset, t2, 20.0, 140.25, 28.0);
        addEnvObs(realSstDataset, t2, 20.25, 140.0, 28.2);

        mockMvc.perform(post("/api/v1/internal/storms/" + storm.getId() + "/environmental-links/generate")
                .header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"dataset_keys\":[\"test-auth-sst-grid\"]}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.links_created").value(2))
            .andExpect(jsonPath("$.quality_breakdown.INTERPOLATED").value(1))
            .andExpect(jsonPath("$.quality_breakdown.APPROXIMATE").value(1));

        mockMvc.perform(get("/api/v1/storms/" + storm.getId() + "/environmental-links"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items[0].spatial_method").value("BILINEAR_INTERPOLATION"))
            .andExpect(jsonPath("$.items[0].matched_value").value(29.0))
            .andExpect(jsonPath("$.items[0].match_quality").value("INTERPOLATED"))
            .andExpect(jsonPath("$.items[1].spatial_method").value("NEAREST_NEIGHBOR"))
            .andExpect(jsonPath("$.items[1].matched_value").value(27.5))
            .andExpect(jsonPath("$.items[1].match_quality").value("APPROXIMATE"));
    }

    @Test
    void antimeridianBilinearInterpolationAndMaxDistanceRejection() throws Exception {
        Instant t1 = Instant.parse("2023-09-03T00:00:00Z");
        Instant t2 = Instant.parse("2023-09-03T06:00:00Z");

        // Storm at +179.95E, corners straddling +-180: +179.875 and -179.875 (+180.125)
        addStormObs(t1, 15.125, 179.95);
        addEnvObs(realSstDataset, t1, 15.0, 179.875, 28.0);
        addEnvObs(realSstDataset, t1, 15.0, -179.875, 29.0);
        addEnvObs(realSstDataset, t1, 15.25, 179.875, 28.0);
        addEnvObs(realSstDataset, t1, 15.25, -179.875, 29.0);

        // Storm far from any grid point (> 50 km) -> UNAVAILABLE with NULL value
        addStormObs(t2, -10.0, 60.0);
        addEnvObs(realSstDataset, t2, -12.0, 62.0, 26.0);

        mockMvc.perform(post("/api/v1/internal/storms/" + storm.getId() + "/environmental-links/generate")
                .header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"dataset_keys\":[\"test-auth-sst-grid\"]}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.quality_breakdown.INTERPOLATED").value(1))
            .andExpect(jsonPath("$.quality_breakdown.UNAVAILABLE").value(1));

        mockMvc.perform(get("/api/v1/storms/" + storm.getId() + "/environmental-links"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items[0].spatial_method").value("BILINEAR_INTERPOLATION"))
            .andExpect(jsonPath("$.items[0].matched_value").value(28.3))
            .andExpect(jsonPath("$.items[1].match_quality").value("UNAVAILABLE"))
            .andExpect(jsonPath("$.items[1].matched_value").value(Matchers.nullValue()));
    }

    @Test
    void temporalTieBreakingAndHistoricalAsOfFutureLeakagePrevention() throws Exception {
        Instant obsTime = Instant.parse("2023-09-04T06:00:00Z");
        addStormObs(obsTime, 12.0, 125.0);

        // Equidistant -3h and +3h -> tie-breaker must prefer earlier (-3h)
        addEnvObs(realSstDataset, obsTime.minusSeconds(3 * 3600), 12.0, 125.0, 27.0);
        addEnvObs(realSstDataset, obsTime.plusSeconds(3 * 3600), 12.0, 125.0, 31.0);

        mockMvc.perform(post("/api/v1/internal/storms/" + storm.getId() + "/environmental-links/generate")
                .header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"dataset_keys\":[\"test-auth-sst-grid\"]}"))
            .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/storms/" + storm.getId() + "/environmental-links"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items[0].matched_value").value(27.0))
            .andExpect(jsonPath("$.items[0].temporal_offset_hours").value(-3.0));

        // Second storm observation 48h later where ONLY a +1h future observation exists -> historical_as_of must reject it
        Instant obsTime2 = Instant.parse("2023-09-06T06:00:00Z");
        addStormObs(obsTime2, 12.0, 125.0);
        addEnvObs(realSstDataset, obsTime2.plusSeconds(3600), 12.0, 125.0, 31.0);

        mockMvc.perform(post("/api/v1/internal/storms/" + storm.getId() + "/environmental-links/recalculate")
                .header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"dataset_keys\":[\"test-auth-sst-grid\"],\"historical_as_of\":true}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.historical_as_of_mode").value(true))
            .andExpect(jsonPath("$.links_created").value(1))
            .andExpect(jsonPath("$.links_updated").value(1))
            .andExpect(jsonPath("$.unavailable_count").value(1));

        mockMvc.perform(get("/api/v1/storms/" + storm.getId() + "/environmental-links"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items[1].match_quality").value("UNAVAILABLE"))
            .andExpect(jsonPath("$.items[1].matched_value").value(Matchers.nullValue()))
            .andExpect(jsonPath("$.items[1].historical_as_of_mode").value(true));
    }

    @Test
    void syntheticDatasetsAreExcludedInProductionAndNeverExposedPublicly() throws Exception {
        Instant t = Instant.parse("2023-09-05T00:00:00Z");
        addStormObs(t, 16.0, 132.0);
        addEnvObs(syntheticSstDataset, t, 16.0, 132.0, 30.5);

        // Production generate without dataset_keys skips synthetic dataset
        mockMvc.perform(post("/api/v1/internal/storms/" + storm.getId() + "/environmental-links/generate")
                .header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.datasets_processed").value(1))
            .andExpect(jsonPath("$.quality_breakdown.UNAVAILABLE").value(1));

        // Explicitly targeting synthetic dataset with allow_synthetic=false returns 400
        mockMvc.perform(post("/api/v1/internal/storms/" + storm.getId() + "/environmental-links/generate")
                .header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"dataset_keys\":[\"synthetic-sst-fixture\"],\"allow_synthetic\":false}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error").value("INVALID_REQUEST"));

        // Explicit test-only allow_synthetic=true links it, but public GET never exposes synthetic links
        mockMvc.perform(post("/api/v1/internal/storms/" + storm.getId() + "/environmental-links/generate")
                .header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"dataset_keys\":[\"synthetic-sst-fixture\"],\"allow_synthetic\":true}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.links_created").value(1));

        mockMvc.perform(get("/api/v1/storms/" + storm.getId() + "/environmental-links"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items[?(@.dataset_key == 'synthetic-sst-fixture')]").isEmpty());
    }

    @Test
    void idempotencyRecalculationStatsPaginationAuthAndBatching() throws Exception {
        // Auth checks
        mockMvc.perform(post("/api/v1/internal/storms/" + storm.getId() + "/environmental-links/generate"))
            .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/internal/storms/" + storm.getId() + "/environmental-links/generate")
                .header("X-Internal-Token", "wrong"))
            .andExpect(status().isForbidden());

        // Invalid storm / dataset references
        mockMvc.perform(post("/api/v1/internal/storms/999999/environmental-links/generate")
                .header("X-Internal-Token", TOKEN))
            .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/v1/internal/storms/" + storm.getId() + "/environmental-links/generate")
                .header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"dataset_keys\":[\"non-existent-dataset\"]}"))
            .andExpect(status().isNotFound());

        // Create 205 observations (> BATCH_SIZE=200) matching the same shared env observation
        Instant baseTime = Instant.parse("2023-09-06T00:00:00Z");
        EnvironmentalObservation sharedEnv = addEnvObs(realSstDataset, baseTime, 14.0, 128.0, 28.8);
        for (int i = 0; i < 205; i++) {
            addStormObs(baseTime.plusSeconds(i * 60L), 14.0, 128.0);
        }

        // First generate -> 205 created
        mockMvc.perform(post("/api/v1/internal/storms/" + storm.getId() + "/environmental-links/generate")
                .header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"dataset_keys\":[\"test-auth-sst-grid\"]}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.links_created").value(205))
            .andExpect(jsonPath("$.links_updated").value(0));

        // Repeat generate -> idempotent (0 created, 0 updated, 205 total)
        mockMvc.perform(post("/api/v1/internal/storms/" + storm.getId() + "/environmental-links/generate")
                .header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"dataset_keys\":[\"test-auth-sst-grid\"]}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.links_created").value(0))
            .andExpect(jsonPath("$.links_updated").value(0));

        // Update environmental observation and recalculate -> 205 updated, no duplicates
        sharedEnv.setValue(29.4);
        envObsRepository.save(sharedEnv);

        mockMvc.perform(post("/api/v1/internal/storms/" + storm.getId() + "/environmental-links/recalculate")
                .header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"dataset_keys\":[\"test-auth-sst-grid\"]}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.links_created").value(0))
            .andExpect(jsonPath("$.links_updated").value(205));

        List<StormEnvironmentalLink> allLinks = linkRepository.findByStormId(storm.getId());
        assertThat(allLinks).hasSize(205);
        assertThat(allLinks).allMatch(l -> Math.abs(l.getMatchedValue() - 29.4) < 1e-6);

        // Pagination & stats
        mockMvc.perform(get("/api/v1/storms/" + storm.getId() + "/environmental-links")
                .param("page", "1")
                .param("size", "50"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(205))
            .andExpect(jsonPath("$.page").value(1))
            .andExpect(jsonPath("$.size").value(50))
            .andExpect(jsonPath("$.items", Matchers.hasSize(50)));

        mockMvc.perform(get("/api/v1/storms/" + storm.getId() + "/environmental-links/stats"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total_storm_observations").value(205))
            .andExpect(jsonPath("$.total_links").value(205))
            .andExpect(jsonPath("$.coverage_by_type.SST.coverage_ratio").value(1.0));
    }
}
