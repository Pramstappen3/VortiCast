package com.vorticast.controller;

import com.vorticast.dto.request.ModelLifecycleRegisterRequest;
import com.vorticast.dto.request.ModelLifecycleTransitionRequest;
import com.vorticast.dto.response.ModelLifecycleDto;
import com.vorticast.dto.response.ModelTrainingRunDto;
import com.vorticast.service.ModelTrainingRegistryService;
import com.vorticast.service.ModelTrainingRegistryService.DuplicateRunException;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class ModelTrainingController {

    private final ModelTrainingRegistryService registryService;
    private final Validator validator;

    public ModelTrainingController(
        ModelTrainingRegistryService registryService,
        Validator validator
    ) {
        this.registryService = registryService;
        this.validator = validator;
    }

    @GetMapping("/models/training/runs")
    public Map<String, Object> listTrainingRuns(
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "20") int size
    ) {
        Page<ModelTrainingRunDto> runs = registryService.listTrainingRuns(page, size);
        return Map.of("total", runs.getTotalElements(), "page", runs.getNumber(), "size", runs.getSize(), "items", runs.getContent());
    }

    @GetMapping("/models/training/runs/{runId}")
    public ModelTrainingRunDto getTrainingRun(@PathVariable String runId) {
        return registryService.getTrainingRun(runId);
    }

    @GetMapping("/models/lifecycle")
    public Map<String, Object> listLifecycleRecords(
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "20") int size
    ) {
        Page<ModelLifecycleDto> recs = registryService.listLifecycleRecords(page, size);
        return Map.of("total", recs.getTotalElements(), "page", recs.getNumber(), "size", recs.getSize(), "items", recs.getContent());
    }

    @GetMapping("/models/lifecycle/{modelName}/{modelVersion}")
    public ModelLifecycleDto getLifecycleRecord(
        @PathVariable String modelName,
        @PathVariable String modelVersion
    ) {
        return registryService.getLifecycleRecord(modelName, modelVersion);
    }

    @PostMapping("/internal/models/training/runs")
    public ResponseEntity<Object> registerTrainingRun(
        @RequestBody(required = false) ModelTrainingRunDto dto
    ) {
        ResponseEntity<Object> validationError = validateBody(dto);
        if (validationError != null) return validationError;
        try {
            return ResponseEntity.status(HttpStatus.CREATED).body(registryService.registerTrainingRun(dto));
        } catch (DuplicateRunException ex) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", "DUPLICATE_TRAINING_RUN", "message", ex.getMessage()));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("error", "INVALID_REQUEST", "message", ex.getMessage()));
        }
    }

    @PostMapping("/internal/models/training/runs/{runId}/transition")
    @SuppressWarnings("unchecked")
    public ResponseEntity<Object> transitionTrainingRun(
        @PathVariable String runId,
        @RequestBody(required = false) Map<String, Object> body
    ) {
        if (body == null || !(body.get("status") instanceof String status) || status.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "INVALID_REQUEST", "message", "status is required."));
        }
        try {
            Double durationSeconds = body.get("duration_seconds") instanceof Number n ? n.doubleValue() : null;
            String errorSummary = body.get("error_summary") instanceof String s ? s : null;
            return ResponseEntity.ok(registryService.transitionTrainingRun(
                runId,
                status,
                body.get("split_manifest") instanceof Map<?, ?> m ? (Map<String, Object>) m : null,
                body.get("artifact_manifest") instanceof Map<?, ?> m ? (Map<String, Object>) m : null,
                body.get("training_manifest") instanceof Map<?, ?> m ? (Map<String, Object>) m : null,
                body.get("validation_metrics") instanceof Map<?, ?> m ? (Map<String, Object>) m : null,
                body.get("test_metrics") instanceof Map<?, ?> m ? (Map<String, Object>) m : null,
                durationSeconds,
                errorSummary
            ));
        } catch (IllegalStateException ex) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", "INVALID_TRAINING_RUN_TRANSITION", "message", ex.getMessage()));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("error", "INVALID_REQUEST", "message", ex.getMessage()));
        }
    }

    @PostMapping("/internal/models/training/runs/recover-interrupted")
    public ResponseEntity<Object> recoverInterruptedRuns(
        @RequestParam(defaultValue = "3600") long staleSeconds,
        @RequestParam(required = false) String reason
    ) {
        Instant cutoff = Instant.now().minusSeconds(Math.max(0, staleSeconds));
        int updated = registryService.markInterruptedRuns(cutoff, reason);
        return ResponseEntity.ok(Map.of("interrupted_count", updated));
    }

    @PostMapping("/internal/models/lifecycle/register")
    public ResponseEntity<Object> registerLifecycle(
        @RequestBody(required = false) ModelLifecycleRegisterRequest dto
    ) {
        ResponseEntity<Object> validationError = validateBody(dto);
        if (validationError != null) return validationError;
        try {
            return ResponseEntity.status(HttpStatus.CREATED).body(registryService.registerModelLifecycle(dto));
        } catch (DuplicateRunException ex) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", "DUPLICATE_LIFECYCLE", "message", ex.getMessage()));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("error", "INVALID_REQUEST", "message", ex.getMessage()));
        }
    }

    @PostMapping("/internal/models/lifecycle/{modelName}/{modelVersion}/transition")
    public ResponseEntity<Object> transitionLifecycle(
        @PathVariable String modelName,
        @PathVariable String modelVersion,
        @RequestBody(required = false) ModelLifecycleTransitionRequest request
    ) {
        ResponseEntity<Object> validationError = validateBody(request);
        if (validationError != null) return validationError;
        try {
            return ResponseEntity.ok(registryService.transitionLifecycle(modelName, modelVersion, request));
        } catch (IllegalStateException ex) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", "INVALID_LIFECYCLE_TRANSITION", "message", ex.getMessage()));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("error", "INVALID_REQUEST", "message", ex.getMessage()));
        }
    }

    private <T> ResponseEntity<Object> validateBody(T body) {
        if (body == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "INVALID_REQUEST", "message", "Request body is required."));
        }
        Set<ConstraintViolation<T>> violations = validator.validate(body);
        if (!violations.isEmpty()) {
            String message = violations.stream()
                .map(v -> v.getPropertyPath() + " " + v.getMessage())
                .sorted()
                .collect(Collectors.joining("; "));
            return ResponseEntity.badRequest().body(Map.of("error", "INVALID_REQUEST", "message", message));
        }
        return null;
    }
}
