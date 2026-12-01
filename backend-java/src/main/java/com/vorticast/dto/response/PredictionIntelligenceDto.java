package com.vorticast.dto.response;

import java.util.List;

public record PredictionIntelligenceDto(
    String reliabilityTier,
    String reliabilityBasis,
    double heuristicScore,
    String inputQualityStatus,
    int observationCount,
    int missingWindCount,
    int missingPressureCount,
    int invalidMeasurementCount,
    Double observationGapHours,
    boolean isStaleInput,
    List<PredictionWarning> warnings,
    PredictionProvenance provenance,
    List<String> limitations
) {
    public record PredictionWarning(
        String code,
        String severity,
        String message
    ) {}

    public record PredictionProvenance(
        String trackModelName,
        String trackModelVersion,
        String intensityModelName,
        String intensityModelVersion,
        boolean provenanceComplete,
        Integer forecastHorizonHours,
        int inputObservationCount,
        String inputSnapshotId,
        boolean environmentalFeaturesUsed,
        long authenticEnvironmentalFeaturesReady
    ) {}
}
