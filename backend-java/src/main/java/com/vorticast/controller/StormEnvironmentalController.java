package com.vorticast.controller;

import com.vorticast.dto.request.StormEnvironmentalMappingRequest;
import com.vorticast.dto.response.StormEnvironmentalLinkResponse;
import com.vorticast.dto.response.StormEnvironmentalMappingResultResponse;
import com.vorticast.dto.response.StormEnvironmentalStatsResponse;
import com.vorticast.service.StormEnvironmentalMappingService;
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
public class StormEnvironmentalController {

    private final StormEnvironmentalMappingService mappingService;
    private final String internalImportToken;

    public StormEnvironmentalController(
        StormEnvironmentalMappingService mappingService,
        @Value("${vorticast.internal-import-token:}") String internalImportToken
    ) {
        this.mappingService = mappingService;
        this.internalImportToken = internalImportToken;
    }

    @PostMapping("/internal/storms/{stormId}/environmental-links/generate")
    public ResponseEntity<Object> generateEnvironmentalLinks(
        @RequestHeader(name = "X-Internal-Token", required = false) String token,
        @PathVariable Integer stormId,
        @RequestBody(required = false) StormEnvironmentalMappingRequest request
    ) {
        ResponseEntity<Object> authError = validateInternalToken(token);
        if (authError != null) {
            return authError;
        }
        try {
            StormEnvironmentalMappingResultResponse result = mappingService.generateLinks(stormId, request);
            return ResponseEntity.ok(result);
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of(
                "error", "INVALID_REQUEST",
                "message", ex.getMessage()
            ));
        }
    }

    @PostMapping("/internal/storms/{stormId}/environmental-links/recalculate")
    public ResponseEntity<Object> recalculateEnvironmentalLinks(
        @RequestHeader(name = "X-Internal-Token", required = false) String token,
        @PathVariable Integer stormId,
        @RequestBody(required = false) StormEnvironmentalMappingRequest request
    ) {
        ResponseEntity<Object> authError = validateInternalToken(token);
        if (authError != null) {
            return authError;
        }
        try {
            StormEnvironmentalMappingResultResponse result = mappingService.recalculateLinks(stormId, request);
            return ResponseEntity.ok(result);
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of(
                "error", "INVALID_REQUEST",
                "message", ex.getMessage()
            ));
        }
    }

    @GetMapping("/storms/{stormId}/environmental-links")
    public Map<String, Object> getStormEnvironmentalLinks(
        @PathVariable Integer stormId,
        @RequestParam(name = "dataset_type", required = false) String datasetType,
        @RequestParam(name = "match_quality", required = false) String matchQuality,
        @RequestParam(name = "include_unavailable", defaultValue = "true") boolean includeUnavailable,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "200") int size
    ) {
        Page<StormEnvironmentalLinkResponse> links = mappingService.getStormLinks(
            stormId, datasetType, matchQuality, includeUnavailable, page, size
        );
        return Map.of(
            "storm_id", stormId,
            "total", links.getTotalElements(),
            "page", links.getNumber(),
            "size", links.getSize(),
            "items", links.getContent()
        );
    }

    @GetMapping("/storms/{stormId}/environmental-links/stats")
    public StormEnvironmentalStatsResponse getStormEnvironmentalStats(
        @PathVariable Integer stormId,
        @RequestParam(name = "dataset_type", required = false) String datasetType
    ) {
        return mappingService.getStormStats(stormId, datasetType);
    }

    private ResponseEntity<Object> validateInternalToken(String token) {
        if (internalImportToken == null || internalImportToken.isBlank()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of(
                "error", "MAPPING_DISABLED",
                "message", "Environmental mapping generation is disabled until VORTICAST_INTERNAL_IMPORT_TOKEN is configured."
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
