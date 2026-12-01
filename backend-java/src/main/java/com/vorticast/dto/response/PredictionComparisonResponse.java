package com.vorticast.dto.response;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public record PredictionComparisonResponse(
    Integer currentPredictionId,
    Integer previousPredictionId,
    boolean predictionChanged,
    Double trackShiftKm,
    Double windSpeedChangeKts,
    boolean modelVersionChanged,
    String previousModelVersion,
    String currentModelVersion,
    String previousIntensityModelVersion,
    String currentIntensityModelVersion,
    Instant currentIssuedAtUtc,
    String summary,
    String evidenceCompleteness,
    List<String> reasonCodes,
    List<DetectedChangeItem> detectedChanges,
    List<String> variablesChanged,
    List<ChangedInputItem> changedInputs,
    String explanationMethod,
    List<EvidenceItem> evidence,
    List<String> limitations
) {
    public record DetectedChangeItem(
        String category,
        String reasonCode,
        Object previousValue,
        Object currentValue,
        Object difference,
        String description
    ) {}

    public record ChangedInputItem(
        String featureName,
        Object previousValue,
        Object currentValue,
        Object difference,
        String description
    ) {}

    public record EvidenceItem(
        String metric,
        String description,
        Map<String, Object> rawData
    ) {}
}
