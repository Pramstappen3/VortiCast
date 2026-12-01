package com.vorticast.dto.ml;

import java.util.List;
import java.util.Map;

public record MlEnvFeatureResponse(
    String featureVersion,
    boolean historicalAsOfMode,
    boolean allowSynthetic,
    int observationsEvaluated,
    int completeCount,
    int partialCount,
    int unavailableCount,
    int futureObservationsRejected,
    int invalidObservationsRejected,
    List<ExtractedFeature> features
) {
    public record ExtractedFeature(
        Integer stormObservationId,
        String featureVersion,
        boolean historicalAsOfMode,
        boolean isSynthetic,
        Double sstC,
        boolean sstAvailable,
        String sstQuality,
        String sstSpatialMethod,
        String sstTemporalMethod,
        Double sstDistanceKm,
        Double sstTimeOffsetHours,
        String sstEnvValidTimeUtc,
        Integer sstLinkId,
        Integer sstDatasetId,
        String sstSourceName,
        String sstSourceVersion,
        Double tchpKjCm2,
        boolean tchpAvailable,
        String tchpQuality,
        String tchpSpatialMethod,
        String tchpTemporalMethod,
        Double tchpDistanceKm,
        Double tchpTimeOffsetHours,
        String tchpEnvValidTimeUtc,
        Integer tchpLinkId,
        Integer tchpDatasetId,
        String tchpSourceName,
        String tchpSourceVersion,
        String featureCompleteness,
        Map<String, Object> provenance
    ) {}
}
