package com.vorticast.controller;

import com.vorticast.dto.request.EnvironmentalIngestionRequest;
import com.vorticast.dto.response.EnvironmentalDatasetResponse;
import com.vorticast.dto.response.EnvironmentalIngestionRunResponse;
import com.vorticast.exception.DatasetMetadataConflictException;
import com.vorticast.service.EnvironmentalIngestionService;
import jakarta.validation.Valid;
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
public class EnvironmentalController {

    private final EnvironmentalIngestionService ingestionService;
    private final String internalImportToken;

    public EnvironmentalController(
        EnvironmentalIngestionService ingestionService,
        @Value("${vorticast.internal-import-token:}") String internalImportToken
    ) {
        this.ingestionService = ingestionService;
        this.internalImportToken = internalImportToken;
    }

    @GetMapping("/environmental/datasets")
    public Map<String, Object> listDatasets(
        @RequestParam(name = "dataset_type", required = false) String datasetType,
        @RequestParam(name = "data_category", required = false) String dataCategory,
        @RequestParam(name = "is_synthetic", required = false) Boolean isSynthetic,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "50") int size
    ) {
        Page<EnvironmentalDatasetResponse> result =
            ingestionService.listDatasets(datasetType, dataCategory, isSynthetic, page, size);
        return Map.of("total", result.getTotalElements(), "items", result.getContent());
    }

    @GetMapping("/environmental/datasets/{datasetKey}/observations")
    public Map<String, Object> getDatasetObservations(
        @PathVariable String datasetKey,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "100") int size
    ) {
        Page<Map<String, Object>> result = ingestionService.getDatasetObservations(datasetKey, page, size);
        return Map.of("total", result.getTotalElements(), "items", result.getContent());
    }

    @PostMapping("/internal/environmental/ingest")
    public ResponseEntity<Object> ingestEnvironmentalData(
        @RequestHeader(name = "X-Internal-Token", required = false) String token,
        @Valid @RequestBody EnvironmentalIngestionRequest request
    ) {
        ResponseEntity<Object> authError = validateInternalToken(token);
        if (authError != null) {
            return authError;
        }
        try {
            return ResponseEntity.ok(ingestionService.ingest(request));
        } catch (DatasetMetadataConflictException ex) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of(
                "error", "METADATA_CONFLICT",
                "message", ex.getMessage()
            ));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of(
                "error", "INVALID_REQUEST",
                "message", ex.getMessage()
            ));
        }
    }

    @GetMapping("/internal/environmental/runs")
    public ResponseEntity<Object> listEnvironmentalRuns(
        @RequestHeader(name = "X-Internal-Token", required = false) String token,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "20") int size
    ) {
        ResponseEntity<Object> authError = validateInternalToken(token);
        if (authError != null) {
            return authError;
        }
        Page<EnvironmentalIngestionRunResponse> runsPage = ingestionService.listRuns(page, size);
        return ResponseEntity.ok(Map.of("total", runsPage.getTotalElements(), "items", runsPage.getContent()));
    }

    private ResponseEntity<Object> validateInternalToken(String token) {
        if (internalImportToken == null || internalImportToken.isBlank()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of(
                "error", "IMPORT_DISABLED",
                "message", "Environmental ingestion is disabled until VORTICAST_INTERNAL_IMPORT_TOKEN is configured."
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
