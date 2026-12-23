package com.vorticast;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.vorticast.entity.Observation;
import com.vorticast.entity.Storm;
import com.vorticast.repository.DataIngestionRunRepository;
import com.vorticast.repository.ObservationRepository;
import com.vorticast.repository.PredictionExplanationRepository;
import com.vorticast.repository.PredictionRepository;
import com.vorticast.repository.SatelliteAnalysisRecordRepository;
import com.vorticast.repository.SatelliteImageRepository;
import com.vorticast.repository.StormEnvironmentalFeatureRepository;
import com.vorticast.repository.StormEnvironmentalFeatureRunRepository;
import com.vorticast.repository.StormEnvironmentalLinkRepository;
import com.vorticast.repository.StormRepository;
import java.time.Instant;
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
class StormFilterTests {

    @Autowired private MockMvc mockMvc;
    @Autowired private StormRepository stormRepository;
    @Autowired private ObservationRepository observationRepository;
    @Autowired private PredictionRepository predictionRepository;
    @Autowired private PredictionExplanationRepository explanationRepository;
    @Autowired private DataIngestionRunRepository ingestionRunRepository;
    @Autowired private StormEnvironmentalFeatureRepository featureRepository;
    @Autowired private StormEnvironmentalFeatureRunRepository featureRunRepository;
    @Autowired private StormEnvironmentalLinkRepository linkRepository;
    @Autowired private SatelliteAnalysisRecordRepository satelliteAnalysisRecordRepository;
    @Autowired private SatelliteImageRepository satelliteImageRepository;

    @BeforeEach
    void setup() {
        satelliteAnalysisRecordRepository.deleteAll();
        satelliteImageRepository.deleteAll();
        featureRepository.deleteAll();
        featureRunRepository.deleteAll();
        linkRepository.deleteAll();
        explanationRepository.deleteAll();
        predictionRepository.deleteAll();
        observationRepository.deleteAll();
        stormRepository.deleteAll();
        ingestionRunRepository.deleteAll();

        Storm freddy = new Storm();
        freddy.setExternalId("2023036S12117");
        freddy.setName("FREDDY");
        freddy.setBasin("SI");
        freddy.setStartTime(Instant.parse("2023-02-05T00:00:00Z"));
        freddy.setEndTime(Instant.parse("2023-03-14T00:00:00Z"));
        stormRepository.save(freddy);

        Storm otis = new Storm();
        otis.setExternalId("2023297N10087");
        otis.setName("OTIS");
        otis.setBasin("EP");
        otis.setStartTime(Instant.parse("2023-10-22T00:00:00Z"));
        otis.setEndTime(Instant.parse("2023-10-25T18:00:00Z"));
        stormRepository.save(otis);

        Storm beryl = new Storm();
        beryl.setExternalId("2024180N11319");
        beryl.setName("BERYL");
        beryl.setBasin("NA");
        beryl.setStartTime(Instant.parse("2024-06-28T00:00:00Z"));
        beryl.setEndTime(Instant.parse("2024-07-09T00:00:00Z"));
        stormRepository.save(beryl);
    }

    @Test
    void noFiltersReturnsAllStorms() throws Exception {
        mockMvc.perform(get("/api/v1/storms"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(3))
            .andExpect(jsonPath("$.items.length()").value(3));
    }

    @Test
    void searchByStormNameIsCaseInsensitive() throws Exception {
        mockMvc.perform(get("/api/v1/storms").param("search", "freddy"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.items[0].name").value("FREDDY"))
            .andExpect(jsonPath("$.items[0].external_id").value("2023036S12117"));
    }

    @Test
    void searchByExternalIdMatches() throws Exception {
        mockMvc.perform(get("/api/v1/storms").param("search", "2023297N10087"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.items[0].name").value("OTIS"));
    }

    @Test
    void yearFilterUsesUtcBoundaries() throws Exception {
        mockMvc.perform(get("/api/v1/storms").param("year", "2023"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(2));

        mockMvc.perform(get("/api/v1/storms").param("year", "2024"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.items[0].name").value("BERYL"));
    }

    @Test
    void basinFilterMatchesExactBasin() throws Exception {
        mockMvc.perform(get("/api/v1/storms").param("basin", "SI"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.items[0].name").value("FREDDY"));
    }

    @Test
    void combinedFiltersWorkTogether() throws Exception {
        mockMvc.perform(get("/api/v1/storms")
                .param("basin", "EP")
                .param("year", "2023")
                .param("search", "oti"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.items[0].name").value("OTIS"));
    }

    @Test
    void searchWithNoMatchesReturnsEmptyList() throws Exception {
        mockMvc.perform(get("/api/v1/storms").param("search", "NONEXISTENT_STORM"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(0))
            .andExpect(jsonPath("$.items.length()").value(0));
    }

    @Test
    void filteredSortingPreservesDescStartTimeAndHandlesNullStartTime() throws Exception {
        Storm undated = new Storm();
        undated.setExternalId("2024999N00000");
        undated.setName("UNDATED");
        undated.setBasin("SI");
        undated.setStartTime(null);
        stormRepository.save(undated);

        mockMvc.perform(get("/api/v1/storms").param("basin", "SI"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(2));

        mockMvc.perform(get("/api/v1/storms").param("year", "2023"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(2))
            .andExpect(jsonPath("$.items[0].name").value("OTIS"))
            .andExpect(jsonPath("$.items[1].name").value("FREDDY"));
    }

    @Test
    void listShowsRecordedPeaksAndLeavesUnknownOnesEmpty() throws Exception {
        Storm otis = stormRepository.findAll().stream().filter(s -> "OTIS".equals(s.getName())).findFirst().orElseThrow();
        observe(otis, "2023-10-24T00:00:00Z", 60.0, 994.0);
        observe(otis, "2023-10-25T03:00:00Z", 145.0, 922.0);
        observe(otis, "2023-10-25T06:00:00Z", null, null);

        mockMvc.perform(get("/api/v1/storms?search=OTIS"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items[0].max_wind_speed_kts").value(145.0))
            .andExpect(jsonPath("$.items[0].min_central_pressure_mb").value(922.0));
        mockMvc.perform(get("/api/v1/storms/" + otis.getId()))
            .andExpect(jsonPath("$.max_wind_speed_kts").value(145.0));
        mockMvc.perform(get("/api/v1/storms?search=BERYL"))
            .andExpect(jsonPath("$.items[0].name").value("BERYL"))
            .andExpect(jsonPath("$.items[0].max_wind_speed_kts").isEmpty());
    }

    private void observe(Storm storm, String time, Double windKts, Double pressureMb) {
        Observation o = new Observation();
        o.setStorm(storm);
        o.setTimestampUtc(Instant.parse(time));
        o.setLatitude(15.0);
        o.setLongitude(-99.0);
        o.setWindSpeedKts(windKts);
        o.setCentralPressureMb(pressureMb);
        observationRepository.save(o);
    }
}
