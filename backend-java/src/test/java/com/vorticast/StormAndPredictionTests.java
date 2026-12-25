package com.vorticast;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.vorticast.client.MlServiceClient;
import com.vorticast.dto.ml.MlPredictResponse;
import com.vorticast.entity.Observation;
import com.vorticast.entity.Storm;
import com.vorticast.exception.MlServiceUnavailableException;
import com.vorticast.repository.ObservationRepository;
import com.vorticast.repository.PredictionExplanationRepository;
import com.vorticast.repository.PredictionRepository;
import com.vorticast.repository.StormRepository;
import java.time.Instant;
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
class StormAndPredictionTests {

    @Autowired private MockMvc mockMvc;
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
        storm.setExternalId("2023297N10087");
        storm.setName("OTIS");
        storm.setBasin("EP");
        storm = stormRepository.save(storm);

        Observation o1 = new Observation();
        o1.setStorm(storm);
        o1.setTimestampUtc(Instant.parse("2023-10-24T06:00:00Z"));
        o1.setLatitude(15.2);
        o1.setLongitude(-98.4);
        o1.setWindSpeedKts(65.0);
        o1.setCentralPressureMb(985.0);
        observationRepository.save(o1);

        Observation o2 = new Observation();
        o2.setStorm(storm);
        o2.setTimestampUtc(Instant.parse("2023-10-24T12:00:00Z"));
        o2.setLatitude(15.8);
        o2.setLongitude(-99.1);
        o2.setWindSpeedKts(75.0);
        o2.setCentralPressureMb(978.0);
        observationRepository.save(o2);
    }

    @Test
    void latestStormsComeFirstByLastObservationAndNeedPositions() throws Exception {
        storm.setEndTime(Instant.parse("2023-10-25T12:00:00Z"));
        stormRepository.save(storm);
        Storm older = new Storm(); // added later, but happened earlier
        older.setExternalId("2005261N21290");
        older.setName("RITA");
        older.setBasin("NA");
        older.setEndTime(Instant.parse("2005-09-26T06:00:00Z"));
        stormRepository.save(older);
        Storm empty = new Storm();
        empty.setExternalId("EMPTY");
        empty.setName("EMPTY");
        empty.setBasin("NA");
        stormRepository.save(empty);

        mockMvc.perform(get("/api/v1/storms").param("latest", "true"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(2))
            .andExpect(jsonPath("$.items[0].name").value("OTIS"))
            .andExpect(jsonPath("$.items[1].name").value("RITA"));
        mockMvc.perform(get("/api/v1/storms"))
            .andExpect(jsonPath("$.total").value(3))
            .andExpect(jsonPath("$.items[0].name").value("EMPTY"));
    }

    @Test
    void listAndGetStormAndAnalytics() throws Exception {
        mockMvc.perform(get("/api/v1/storms").param("basin", "EP"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.items[0].name").value("OTIS"));

        mockMvc.perform(get("/api/v1/storms/" + storm.getId() + "/analytics"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total_observations").value(2))
            .andExpect(jsonPath("$.max_wind_speed_kts").value(75.0))
            .andExpect(jsonPath("$.min_central_pressure_mb").value(978.0))
            .andExpect(jsonPath("$.duration_hours").value(6.0));
    }

    @Test
    void generatePredictionCallsMlServiceAndPersists() throws Exception {
        when(mlServiceClient.predict(any())).thenReturn(new MlPredictResponse(
            16.95, -100.42, 82.3, "knots", 24,
            "BaselineRidgeTrackModel", "1.0.0",
            "BaselineRidgeIntensityModel", "1.0.0",
            Map.of("curr_lat", 15.8, "curr_lon", -99.1), null, null
        ));

        mockMvc.perform(post("/api/v1/predictions")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"storm_id\":" + storm.getId() + ",\"forecast_horizon_hours\":24}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.predicted_latitude").value(16.95))
            .andExpect(jsonPath("$.predicted_wind_speed_kts").value(82.3))
            .andExpect(jsonPath("$.model_name").value("BaselineRidgeTrackModel"))
            .andExpect(jsonPath("$.model_version").value("1.0.0"))
            .andExpect(jsonPath("$.intensity_model_name").value("BaselineRidgeIntensityModel"))
            .andExpect(jsonPath("$.intensity_model_version").value("1.0.0"));
    }

    @Test
    void generatePredictionRejectsUnsupportedHorizon() throws Exception {
        for (int hours : new int[] {6, 72}) {
            mockMvc.perform(post("/api/v1/predictions")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"storm_id\":" + storm.getId() + ",\"forecast_horizon_hours\":" + hours + "}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("UNSUPPORTED_FORECAST_HORIZON"))
                .andExpect(jsonPath("$.details.supported_hours").value(24));
        }
    }

    @Test
    void generatePredictionReturns503WhenMlServiceUnavailable() throws Exception {
        when(mlServiceClient.predict(any())).thenThrow(new MlServiceUnavailableException("Connection refused"));

        mockMvc.perform(post("/api/v1/predictions")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"storm_id\":" + storm.getId() + ",\"forecast_horizon_hours\":24}"))
            .andExpect(status().isServiceUnavailable())
            .andExpect(jsonPath("$.error").value("ML_SERVICE_UNAVAILABLE"));
    }

    @Test
    void predictionComparisonDetectsModelVersionChange() throws Exception {
        when(mlServiceClient.predict(any())).thenReturn(new MlPredictResponse(
            16.95, -100.42, 82.3, "knots", 24,
            "BaselineRidgeTrackModel", "1.0.0",
            "BaselineRidgeIntensityModel", "1.0.0",
            Map.of("curr_lat", 15.8), null, null
        ));
        mockMvc.perform(post("/api/v1/predictions")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"storm_id\":" + storm.getId() + ",\"forecast_horizon_hours\":24}"))
            .andExpect(status().isCreated());

        when(mlServiceClient.predict(any())).thenReturn(new MlPredictResponse(
            17.20, -100.80, 85.0, "knots", 24,
            "BaselineRidgeTrackModel", "2.0.0",
            "BaselineRidgeIntensityModel", "2.0.0",
            Map.of("curr_lat", 15.8), null, null
        ));
        String secondBody = mockMvc.perform(post("/api/v1/predictions")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"storm_id\":" + storm.getId() + ",\"forecast_horizon_hours\":24}"))
            .andExpect(status().isCreated())
            .andReturn().getResponse().getContentAsString();

        Integer secondId = com.fasterxml.jackson.databind.json.JsonMapper.builder().build()
            .readTree(secondBody).get("id").asInt();

        mockMvc.perform(get("/api/v1/predictions/" + secondId + "/changes"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.model_version_changed").value(true))
            .andExpect(jsonPath("$.previous_model_version").value("1.0.0"))
            .andExpect(jsonPath("$.current_model_version").value("2.0.0"));
    }
}

