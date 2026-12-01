package com.vorticast.controller;

import com.vorticast.dto.request.StormIngestionBatchRequest;
import com.vorticast.dto.response.DataIngestionRunResponse;
import com.vorticast.service.StormIngestionService;
import jakarta.validation.Valid;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/internal/ingestion")
public class IngestionController {

    private final StormIngestionService ingestionService;
    private final String internalImportToken;

    public IngestionController(
        StormIngestionService ingestionService,
        @Value("${vorticast.internal-import-token:}") String internalImportToken
    ) {
        this.ingestionService = ingestionService;
        this.internalImportToken = internalImportToken;
    }

    @PostMapping("/storms")
    public ResponseEntity<Object> ingestStormBatch(
        @RequestHeader(name = "X-Internal-Token", required = false) String token,
        @Valid @RequestBody StormIngestionBatchRequest request
    ) {
        ResponseEntity<Object> authError = validateInternalToken(token);
        if (authError != null) {
            return authError;
        }
        return ResponseEntity.status(HttpStatus.OK).body(ingestionService.ingestBatch(request));
    }

    @GetMapping("/runs")
    public ResponseEntity<Object> listIngestionRuns(
        @RequestHeader(name = "X-Internal-Token", required = false) String token,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "20") int size
    ) {
        ResponseEntity<Object> authError = validateInternalToken(token);
        if (authError != null) {
            return authError;
        }
        List<DataIngestionRunResponse> runs = ingestionService.listRuns(page, size);
        return ResponseEntity.ok(Map.of("total", runs.size(), "items", runs));
    }

    private ResponseEntity<Object> validateInternalToken(String token) {
        if (internalImportToken == null || internalImportToken.isBlank()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of(
                "error", "IMPORT_DISABLED",
                "message", "Data ingestion is disabled until VORTICAST_INTERNAL_IMPORT_TOKEN is configured."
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
