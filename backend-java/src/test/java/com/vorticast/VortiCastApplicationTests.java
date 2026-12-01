package com.vorticast;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.vorticast.client.MlServiceClient;
import com.vorticast.dto.ml.MlHealthResponse;
import com.vorticast.entity.Storm;
import com.vorticast.repository.StormRepository;
import java.util.Optional;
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
class VortiCastApplicationTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private StormRepository stormRepository;

    @MockitoBean
    private MlServiceClient mlServiceClient;

    @Test
    void contextLoadsAndRepositoryPersistsStorm() {
        Storm storm = new Storm();
        storm.setExternalId("2023297N10087_APP_TEST");
        storm.setName("OTIS");
        storm.setBasin("EP");
        Storm saved = stormRepository.save(storm);

        assertThat(saved.getId()).isNotNull();
        assertThat(stormRepository.findByExternalId("2023297N10087_APP_TEST")).isPresent();
    }

    @Test
    void healthEndpointReturnsSnakeCaseJsonWhenMlServiceAvailable() throws Exception {
        when(mlServiceClient.checkHealth()).thenReturn(Optional.of(
            new MlHealthResponse("ok", "VortiCast ML Service", "1.0.0", "1.0.0", true, true, "1.0.0", "1.0.0")
        ));

        mockMvc.perform(get("/api/v1/health"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("ok"))
            .andExpect(jsonPath("$.database.connected").value(true))
            .andExpect(jsonPath("$.ml_service.available").value(true))
            .andExpect(jsonPath("$.ml_service.configured_model_version").value("1.0.0"))
            .andExpect(jsonPath("$.ml_service.track_model_version").value("1.0.0"))
            .andExpect(jsonPath("$.ml_service.intensity_model_version").value("1.0.0"))
            .andExpect(jsonPath("$.ml_service.track_model_available").value(true));
    }

    @Test
    void healthEndpointHandlesUnreachableMlServiceGracefully() throws Exception {
        when(mlServiceClient.checkHealth()).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/v1/health"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("ok"))
            .andExpect(jsonPath("$.ml_service.available").value(false))
            .andExpect(jsonPath("$.ml_service.status").value("unreachable"));
    }
}

