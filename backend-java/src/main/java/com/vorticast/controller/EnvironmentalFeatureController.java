package com.vorticast.controller;

import com.vorticast.dto.request.StormEnvironmentalFeatureRequest;
import com.vorticast.dto.response.StormEnvironmentalFeatureGenerationResultResponse;
import com.vorticast.dto.response.StormEnvironmentalFeatureResponse;
import com.vorticast.dto.response.StormEnvironmentalFeatureRunResponse;
import com.vorticast.service.EnvironmentalFeatureService;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class EnvironmentalFeatureController {

    private final EnvironmentalFeatureService featureService;
    private final String internalImportToken;

    public EnvironmentalFeatureController(
        EnvironmentalFeatureService featureService,
        @Value("${vorticast.internal-import-token:}") String internalImportToken
    ) {
        this.featureService = featureService;
        this.internalImportToken = internalImportToken;
    }

    @PostMapping("/internal/storms/{stormId}/environmental-features/generate")
    public ResponseEntity<Object> generateEnvironmentalFeatures(
        @RequestHeader(name = "X-Internal-Token", required = false) String token,
        @PathVariable Integer stormId,
        @RequestBody(required = false) StormEnvironmentalFeatureRequest request
    ) {
        ResponseEntity<Object> authError = validateInternalToken(token);
        if (authError != null) {
            return authError;
        }
        try {
            StormEnvironmentalFeatureGenerationResultResponse result =
                featureService.generateFeatures(stormId, request);
            return ResponseEntity.ok(result);
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of(
                "error", "INVALID_REQUEST",
                "message", ex.getMessage()
            ));
        }
    }

    @GetMapping("/internal/storms/{stormId}/environmental-features/runs")
    public ResponseEntity<Object> listFeatureRuns(
        @RequestHeader(name = "X-Internal-Token", required = false) String token,
        @PathVariable Integer stormId,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "20") int size
    ) {
        ResponseEntity<Object> authError = validateInternalToken(token);
        if (authError != null) {
            return authError;
        }
        Page<StormEnvironmentalFeatureRunResponse> runs = featureService.listFeatureRuns(stormId, page, size);
        return ResponseEntity.ok(Map.of("total", runs.getTotalElements(), "items", runs.getContent()));
    }

    @GetMapping("/storms/{stormId}/environmental-features")
    public Map<String, Object> getStormEnvironmentalFeatures(
        @PathVariable Integer stormId,
        @RequestParam(name = "historical_as_of_mode", required = false) Boolean historicalAsOfMode,
        @RequestParam(name = "feature_completeness", required = false) String completeness,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "200") int size
    ) {
        Page<StormEnvironmentalFeatureResponse> features =
            featureService.getStormFeatures(stormId, historicalAsOfMode, completeness, page, size);
        return Map.of(
            "storm_id", stormId,
            "total", features.getTotalElements(),
            "page", features.getNumber(),
            "size", features.getSize(),
            "items", features.getContent()
        );
    }

    private ResponseEntity<Object> validateInternalToken(String token) {
        if (internalImportToken == null || internalImportToken.isBlank()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of(
                "error", "FEATURE_ENGINEERING_DISABLED",
                "message", "Environmental feature generation is disabled until VORTICAST_INTERNAL_IMPORT_TOKEN is configured."
            ));
        }
        if (token == null || token.isBlank()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of(
                "error", "UNAUTHORIZED",
                "message", "Missing X-Internal-Token header."
            ));
        }
        boolean valid = MessageDigest.isEqual(
            token.getBytes(StandardCharsets.UTF_8),
            internalImportToken.getBytes(StandardCharsets.UTF_8)
        );
        if (!valid) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of(
                "error", "FORBIDDEN",
                "message", "Invalid X-Internal-Token header."
            ));
        }
        return null;
    }
}
