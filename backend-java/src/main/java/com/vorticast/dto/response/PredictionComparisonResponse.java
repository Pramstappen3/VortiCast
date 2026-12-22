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
    ChangeAttribution changeAttribution,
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

    /** Splits the change between two forecasts across model factors. Null when it cannot be computed. */
    public record ChangeAttribution(
        String method,
        List<FactorChange> factors,
        Double unattributedWindKts,
        List<String> imputedFactors
    ) {}

    /** One factor's share of the change. Track values are kilometres north and east (negative: south, west). */
    public record FactorChange(
        String factor,
        String label,
        Double previousWindKts,
        Double currentWindKts,
        Double windChangeKts,
        Double trackNorthKm,
        Double trackEastKm
    ) {}

    public record EvidenceItem(
        String metric,
        String description,
        Map<String, Object> rawData
    ) {}
}
