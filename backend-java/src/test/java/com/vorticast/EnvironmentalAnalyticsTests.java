package com.vorticast;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.vorticast.entity.EnvironmentalDataset;
import com.vorticast.entity.EnvironmentalIngestionRun;
import com.vorticast.entity.EnvironmentalObservation;
import com.vorticast.entity.Observation;
import com.vorticast.entity.Storm;
import com.vorticast.entity.StormEnvironmentalFeature;
import com.vorticast.entity.StormEnvironmentalFeatureRun;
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
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@SuppressWarnings("null")
class EnvironmentalAnalyticsTests {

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

    private Storm storm;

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
        storm.setExternalId("2023_ENV_ANALYTICS");
        storm.setName("ENVANA");
        storm.setBasin("WP");
        storm = stormRepository.save(storm);
    }

    @Test
    void emptyDatabaseReturnsZeroCountsAndNullAggregatesSafely() throws Exception {
        mockMvc.perform(get("/api/v1/analytics/environmental/overview"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total_datasets").value(0))
            .andExpect(jsonPath("$.real_datasets").value(0))
            .andExpect(jsonPath("$.synthetic_datasets").value(0))
            .andExpect(jsonPath("$.total_environmental_observations").value(0))
            .andExpect(jsonPath("$.total_engineered_features").value(0));

        mockMvc.perform(get("/api/v1/analytics/environmental/variables"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.sst.valid_count").value(0))
            .andExpect(jsonPath("$.sst.min").value(Matchers.nullValue()))
            .andExpect(jsonPath("$.sst.average").value(Matchers.nullValue()))
            .andExpect(jsonPath("$.tchp.valid_count").value(0))
            .andExpect(jsonPath("$.tchp.average").value(Matchers.nullValue()));

        mockMvc.perform(get("/api/v1/analytics/environmental/cyclones/" + storm.getId()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.has_records").value(false))
            .andExpect(jsonPath("$.sst.average").value(Matchers.nullValue()))
            .andExpect(jsonPath("$.tchp.average").value(Matchers.nullValue()));

        mockMvc.perform(get("/api/v1/analytics/environmental/cyclones/999999"))
            .andExpect(status().isNotFound());
    }

    @Test
    void overviewCoverageVariablesQualityAndSyntheticExclusion() throws Exception {
        EnvironmentalDataset realSst = saveDataset("real-sst-2023", "SST", "NOAA_OISST", "K", false, "sha-real-sst");
        EnvironmentalDataset realTchp = saveDataset("real-tchp-2023", "TCHP", "NOAA_TCHP", "kJ/cm2", false, "sha-real-tchp");
        EnvironmentalDataset synthSst = saveDataset("synth-sst-2023", "SST", "SYNTHETIC", "degC", true, "sha-synth");

        Instant t1 = Instant.parse("2023-08-10T00:00:00Z");
        Instant t2 = Instant.parse("2023-09-10T00:00:00Z");
        saveEnvObs(realSst, t1, 15.0, 130.0, 301.15, "K");     // 28.0 degC
        saveEnvObs(realSst, t2, 16.0, 131.0, 303.15, "K");     // 30.0 degC
        saveEnvObs(realTchp, t1, 15.0, 130.0, 80.0, "kJ/cm2");
        saveEnvObs(synthSst, t1, 15.0, 130.0, 40.0, "degC");   // must be excluded by default!

        saveIngestRun(realSst, "COMPLETED");
        saveIngestRun(synthSst, "FAILED");

        Observation o1 = saveStormObs(t1, 15.0, 130.0);
        Observation o2 = saveStormObs(t2, 16.0, 131.0);

        StormEnvironmentalFeatureRun realRun = saveFeatureRun(false, true, "COMPLETED", 2, 2);
        StormEnvironmentalFeatureRun synthRun = saveFeatureRun(true, true, "FAILED", 1, 0);

        // o1: historical-as-of, COMPLETE (EXACT SST + INTERPOLATED TCHP)
        saveFeature(o1, realRun, true, false, 28.0, true, "EXACT", 80.0, true, "INTERPOLATED", "COMPLETE");
        // o2: non-historical, PARTIAL (APPROXIMATE SST, missing TCHP -> null)
        saveFeature(o2, realRun, false, false, 30.0, true, "APPROXIMATE", null, false, "UNAVAILABLE", "PARTIAL");
        // o2 synthetic feature (excluded by default!)
        saveFeature(o2, synthRun, true, true, 40.0, true, "EXACT", 120.0, true, "EXACT", "COMPLETE");

        // Overview (include_synthetic=false)
        mockMvc.perform(get("/api/v1/analytics/environmental/overview"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total_datasets").value(2))
            .andExpect(jsonPath("$.real_datasets").value(2))
            .andExpect(jsonPath("$.synthetic_datasets").value(1))
            .andExpect(jsonPath("$.real_environmental_observations").value(3))
            .andExpect(jsonPath("$.synthetic_environmental_observations").value(1))
            .andExpect(jsonPath("$.total_engineered_features").value(2))
            .andExpect(jsonPath("$.real_engineered_features").value(2))
            .andExpect(jsonPath("$.synthetic_engineered_features").value(1))
            .andExpect(jsonPath("$.successful_ingestion_runs").value(1))
            .andExpect(jsonPath("$.failed_ingestion_runs").value(1));

        // Dataset coverage pagination & synthetic exclusion
        mockMvc.perform(get("/api/v1/analytics/environmental/datasets").param("page", "0").param("size", "1"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(2))
            .andExpect(jsonPath("$.items", Matchers.hasSize(1)))
            .andExpect(jsonPath("$.items[0].dataset_key").value("real-sst-2023"))
            .andExpect(jsonPath("$.items[0].observation_count").value(2));

        // Variable analytics: SST K->C (28.0, 30.0 -> avg 29.0; synth 40.0 excluded)
        mockMvc.perform(get("/api/v1/analytics/environmental/variables"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.sst.valid_count").value(2))
            .andExpect(jsonPath("$.sst.min").value(28.0))
            .andExpect(jsonPath("$.sst.max").value(30.0))
            .andExpect(jsonPath("$.sst.average").value(29.0))
            .andExpect(jsonPath("$.tchp.valid_count").value(1))
            .andExpect(jsonPath("$.tchp.unavailable_count").value(1))
            .andExpect(jsonPath("$.tchp.average").value(80.0))
            .andExpect(jsonPath("$.time_distribution", Matchers.hasSize(2)));

        // Feature quality & historical-as-of separation
        mockMvc.perform(get("/api/v1/analytics/environmental/feature-quality"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total_features").value(2))
            .andExpect(jsonPath("$.completeness_breakdown.COMPLETE").value(1))
            .andExpect(jsonPath("$.completeness_breakdown.PARTIAL").value(1))
            .andExpect(jsonPath("$.sst_mapping_quality_breakdown.EXACT").value(1))
            .andExpect(jsonPath("$.sst_mapping_quality_breakdown.APPROXIMATE").value(1))
            .andExpect(jsonPath("$.tchp_mapping_quality_breakdown.INTERPOLATED").value(1))
            .andExpect(jsonPath("$.tchp_mapping_quality_breakdown.UNAVAILABLE").value(1))
            .andExpect(jsonPath("$.historical_as_of_count").value(1))
            .andExpect(jsonPath("$.non_historical_count").value(1))
            .andExpect(jsonPath("$.run_success_rate").value(1.0));

        // Cyclone-level analytics with historical_as_of_mode filter
        mockMvc.perform(get("/api/v1/analytics/environmental/cyclones/" + storm.getId())
                .param("historical_as_of_mode", "true"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.usable_feature_records").value(1))
            .andExpect(jsonPath("$.sst.average").value(28.0))
            .andExpect(jsonPath("$.tchp.average").value(80.0));

        // Generation history excludes synthetic run by default
        mockMvc.perform(get("/api/v1/analytics/environmental/generation-history"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.items[0].status").value("COMPLETED"));
    }

    private EnvironmentalDataset saveDataset(
        String key, String type, String source, String units, boolean synth, String sha
    ) {
        EnvironmentalDataset ds = new EnvironmentalDataset();
        ds.setDatasetKey(key);
        ds.setDatasetType(type);
        ds.setDataCategory("OBSERVATIONAL");
        ds.setSourceName(source);
        ds.setVariableName(type.toLowerCase());
        ds.setUnits(units);
        ds.setIsSynthetic(synth);
        ds.setChecksumSha256(sha);
        return envDatasetRepository.save(ds);
    }

    private void saveEnvObs(EnvironmentalDataset ds, Instant time, double lat, double lon, double val, String units) {
        EnvironmentalObservation eo = new EnvironmentalObservation();
        eo.setDataset(ds);
        eo.setValidTimeUtc(time);
        eo.setLatitude(lat);
        eo.setLongitude(lon);
        eo.setValue(val);
        eo.setUnits(units);
        envObsRepository.save(eo);
    }

    private void saveIngestRun(EnvironmentalDataset ds, String status) {
        EnvironmentalIngestionRun r = new EnvironmentalIngestionRun();
        r.setDataset(ds);
        r.setDatasetKey(ds.getDatasetKey());
        r.setSourceName(ds.getSourceName());
        r.setStatus(status);
        envRunRepository.save(r);
    }

    private Observation saveStormObs(Instant time, double lat, double lon) {
        Observation o = new Observation();
        o.setStorm(storm);
        o.setTimestampUtc(time);
        o.setLatitude(lat);
        o.setLongitude(lon);
        return observationRepository.save(o);
    }

    private StormEnvironmentalFeatureRun saveFeatureRun(
        boolean allowSynth, boolean hist, String status, int evaluated, int inserted
    ) {
        StormEnvironmentalFeatureRun r = new StormEnvironmentalFeatureRun();
        r.setStorm(storm);
        r.setAllowSynthetic(allowSynth);
        r.setHistoricalAsOfMode(hist);
        r.setStatus(status);
        r.setObservationsEvaluated(evaluated);
        r.setFeaturesInserted(inserted);
        return featureRunRepository.save(r);
    }

    private void saveFeature(
        Observation obs, StormEnvironmentalFeatureRun run, boolean hist, boolean synth,
        Double sstC, boolean sstAvail, String sstQual,
        Double tchp, boolean tchpAvail, String tchpQual,
        String completeness
    ) {
        StormEnvironmentalFeature f = new StormEnvironmentalFeature();
        f.setStorm(storm);
        f.setStormObservation(obs);
        f.setFeatureRun(run);
        f.setFeatureVersion("1.0.0");
        f.setHistoricalAsOfMode(hist);
        f.setIsSynthetic(synth);
        f.setSstC(sstC);
        f.setSstAvailable(sstAvail);
        f.setSstQuality(sstQual);
        f.setTchpKjCm2(tchp);
        f.setTchpAvailable(tchpAvail);
        f.setTchpQuality(tchpQual);
        f.setFeatureCompleteness(completeness);
        featureRepository.save(f);
    }
}
