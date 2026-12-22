package com.vorticast;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.vorticast.client.MlServiceClient;
import com.vorticast.entity.Observation;
import com.vorticast.entity.Storm;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@SuppressWarnings("null")
class AnalyticsControllerTests {

    @Autowired private MockMvc mockMvc;
    @Autowired private StormRepository stormRepository;
    @Autowired private ObservationRepository observationRepository;
    @Autowired private PredictionRepository predictionRepository;
    @Autowired private PredictionExplanationRepository explanationRepository;
    @Autowired private StormEnvironmentalFeatureRepository featureRepository;
    @Autowired private StormEnvironmentalFeatureRunRepository featureRunRepository;
    @Autowired private StormEnvironmentalLinkRepository linkRepository;
    @MockitoBean private MlServiceClient mlServiceClient;

    private Storm s1;
    private Storm s2;

    @BeforeEach
    void setup() {
        featureRepository.deleteAll();
        featureRunRepository.deleteAll();
        linkRepository.deleteAll();
        explanationRepository.deleteAll();
        predictionRepository.deleteAll();
        observationRepository.deleteAll();
        stormRepository.deleteAll();

        s1 = new Storm();
        s1.setExternalId("2023_OTIS");
        s1.setName("OTIS");
        s1.setBasin("EP");
        s1.setStartTime(Instant.parse("2023-10-24T06:00:00Z"));
        s1 = stormRepository.save(s1);

        Observation o1 = new Observation();
        o1.setStorm(s1);
        o1.setTimestampUtc(Instant.parse("2023-10-24T06:00:00Z"));
        o1.setLatitude(15.0);
        o1.setLongitude(-98.0);
        o1.setWindSpeedKts(60.0);
        o1.setCentralPressureMb(990.0);
        observationRepository.save(o1);

        Observation o2 = new Observation();
        o2.setStorm(s1);
        o2.setTimestampUtc(Instant.parse("2023-10-24T12:00:00Z"));
        o2.setLatitude(15.8);
        o2.setLongitude(-99.0);
        o2.setWindSpeedKts(null); // missing wind must stay excluded from avg/max
        observationRepository.save(o2);

        s2 = new Storm();
        s2.setExternalId("2023_BIPARJOY");
        s2.setName("BIPARJOY");
        s2.setBasin("NI");
        s2.setStartTime(Instant.parse("2023-06-06T06:00:00Z"));
        s2 = stormRepository.save(s2);
    }

    @Test
    void overviewFrequencyIntensityAndCompareEndpoints() throws Exception {
        mockMvc.perform(get("/api/v1/analytics/overview"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total_cyclones").value(2))
            .andExpect(jsonPath("$.total_observations").value(2))
            .andExpect(jsonPath("$.cyclones_with_sufficient_observations").value(1))
            .andExpect(jsonPath("$.max_recorded_wind_kts").value(60.0))
            .andExpect(jsonPath("$.max_recorded_wind_storm").isNotEmpty())
            .andExpect(jsonPath("$.avg_recorded_wind_kts").value(60.0));

        mockMvc.perform(get("/api/v1/analytics/cyclones/frequency"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.by_year[0].year").value(2023))
            .andExpect(jsonPath("$.by_year[0].cyclone_count").value(2));

        mockMvc.perform(get("/api/v1/analytics/cyclones/intensity"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.valid_wind_observations").value(1))
            .andExpect(jsonPath("$.storms", Matchers.hasSize(2)));

        mockMvc.perform(get("/api/v1/analytics/cyclones/compare").param("ids", s1.getId() + "," + s2.getId()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.cyclones", Matchers.hasSize(2)))
            .andExpect(jsonPath("$.cyclones[0].max_wind_kts").value(60.0))
            .andExpect(jsonPath("$.cyclones[1].max_wind_kts").value(Matchers.nullValue()));
    }

    @Test
    void compareMissingStormReturns404() throws Exception {
        mockMvc.perform(get("/api/v1/analytics/cyclones/compare").param("ids", "99999"))
            .andExpect(status().isNotFound());
    }

    @Test
    void emptyDatabaseReturnsNullWindStatsSafely() throws Exception {
        observationRepository.deleteAll();
        stormRepository.deleteAll();

        mockMvc.perform(get("/api/v1/analytics/overview"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total_cyclones").value(0))
            .andExpect(jsonPath("$.max_recorded_wind_kts").value(Matchers.nullValue()));
    }
}

