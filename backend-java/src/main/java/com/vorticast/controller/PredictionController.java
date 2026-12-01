package com.vorticast.controller;

import com.vorticast.dto.request.PredictionRequestDto;
import com.vorticast.dto.response.PredictionComparisonResponse;
import com.vorticast.dto.response.PredictionResponseDto;
import com.vorticast.entity.Prediction;
import com.vorticast.exception.ResourceNotFoundException;
import com.vorticast.repository.PredictionRepository;
import com.vorticast.service.PredictionComparisonService;
import com.vorticast.service.PredictionIntelligenceService;
import com.vorticast.service.PredictionService;
import jakarta.validation.Valid;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/predictions")
public class PredictionController {

    private final PredictionService predictionService;
    private final PredictionComparisonService comparisonService;
    private final PredictionRepository predictionRepository;
    private final PredictionIntelligenceService intelligenceService;

    public PredictionController(
        PredictionService predictionService,
        PredictionComparisonService comparisonService,
        PredictionRepository predictionRepository,
        PredictionIntelligenceService intelligenceService
    ) {
        this.predictionService = predictionService;
        this.comparisonService = comparisonService;
        this.predictionRepository = predictionRepository;
        this.intelligenceService = intelligenceService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public PredictionResponseDto generatePrediction(@Valid @RequestBody PredictionRequestDto request) {
        return predictionService.generatePrediction(request);
    }

    @GetMapping("/{predictionId}")
    public PredictionResponseDto getPrediction(@PathVariable Integer predictionId) {
        Prediction pred = predictionRepository.findById(Objects.requireNonNull(predictionId))
            .orElseThrow(() -> new ResourceNotFoundException("Prediction", predictionId));
        return intelligenceService.toDtoWithIntelligence(pred);
    }

    @GetMapping("/{predictionId}/changes")
    public PredictionComparisonResponse getPredictionChanges(@PathVariable Integer predictionId) {
        return comparisonService.explainPredictionChanges(predictionId);
    }
}
