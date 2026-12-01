package com.vorticast.controller;

import com.vorticast.dto.response.ModelEvaluationHistoryResponse;
import com.vorticast.dto.response.ModelEvaluationReportDto;
import com.vorticast.service.ModelEvaluationService;
import jakarta.validation.Valid;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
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
@RequestMapping("/api/v1/models/performance")
public class ModelPerformanceController {

    private final ModelEvaluationService evaluationService;
    private final String internalImportToken;

    public ModelPerformanceController(
        ModelEvaluationService evaluationService,
        @Value("${vorticast.internal-import-token:}") String internalImportToken
    ) {
        this.evaluationService = evaluationService;
        this.internalImportToken = internalImportToken;
    }

    @GetMapping("/latest")
    public ResponseEntity<Object> getLatestPerformance() {
        return evaluationService.getLatestEvaluation()
            .<ResponseEntity<Object>>map(ResponseEntity::ok)
            .orElseGet(() -> ResponseEntity.ok(Map.of(
                "available", false,
                "message", "No genuine model evaluation reports have been imported yet."
            )));
    }

    @GetMapping("/history")
    public ModelEvaluationHistoryResponse getPerformanceHistory(
        @RequestParam(name = "model_name", required = false) String modelName,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "20") int size
    ) {
        return evaluationService.getEvaluationHistory(modelName, page, size);
    }

    @PostMapping("/import")
    public ResponseEntity<Object> importEvaluationReport(
        @RequestHeader(name = "X-Internal-Token", required = false) String token,
        @Valid @RequestBody ModelEvaluationReportDto report
    ) {
        if (internalImportToken == null || internalImportToken.isBlank()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of(
                "error", "IMPORT_DISABLED",
                "message", "Evaluation imports are disabled until VORTICAST_INTERNAL_IMPORT_TOKEN is configured."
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

        return ResponseEntity.status(HttpStatus.CREATED).body(evaluationService.importEvaluation(report));
    }
}
