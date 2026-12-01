package com.vorticast.controller;

import com.vorticast.client.MlServiceClient;
import com.vorticast.dto.ml.MlHealthResponse;
import com.vorticast.dto.response.HealthResponse;
import java.sql.Connection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class HealthController {

    private final DataSource dataSource;
    private final MlServiceClient mlServiceClient;
    private final String environment;

    public HealthController(
        DataSource dataSource,
        MlServiceClient mlServiceClient,
        @Value("${vorticast.environment:development}") String environment
    ) {
        this.dataSource = dataSource;
        this.mlServiceClient = mlServiceClient;
        this.environment = environment;
    }

    @GetMapping("/health")
    public HealthResponse getHealth() {
        Map<String, Object> dbStatus = new LinkedHashMap<>();
        try (Connection conn = dataSource.getConnection()) {
            boolean valid = conn.isValid(2);
            dbStatus.put("connected", valid);
            dbStatus.put("engine", conn.getMetaData().getDatabaseProductName());
        } catch (Exception ex) {
            dbStatus.put("connected", false);
            dbStatus.put("error", ex.getMessage());
        }

        Map<String, Object> mlStatus = new LinkedHashMap<>();
        Optional<MlHealthResponse> mlHealth = mlServiceClient.checkHealth();
        if (mlHealth.isPresent()) {
            MlHealthResponse ml = mlHealth.get();
            mlStatus.put("available", true);
            mlStatus.put("status", ml.status());
            mlStatus.put("configured_model_version", ml.configuredModelVersion());
            mlStatus.put("track_model_available", ml.trackModelAvailable());
            mlStatus.put("intensity_model_available", ml.intensityModelAvailable());
            mlStatus.put("track_model_version", ml.trackModelVersion());
            mlStatus.put("intensity_model_version", ml.intensityModelVersion());
        } else {
            mlStatus.put("available", false);
            mlStatus.put("status", "unreachable");
        }

        return new HealthResponse(
            "ok",
            "VortiCast",
            "0.1.0",
            environment,
            dbStatus,
            mlStatus,
            "VortiCast is an educational and research prototype, not an official or operational weather-warning system."
        );
    }
}

