package com.vorticast.dto.ml;

import java.time.Instant;
import java.util.List;

public record MlEnvFeatureRequest(
    String featureVersion,
    boolean historicalAsOfMode,
    boolean allowSynthetic,
    List<ObservationInput> observations
) {
    public record ObservationInput(
        Integer stormObservationId,
        Instant stormObservationTimeUtc,
        List<LinkInput> links
    ) {}

    public record LinkInput(
        Integer linkId,
        Integer datasetId,
        String datasetKey,
        String datasetType,
        String sourceName,
        String sourceVersion,
        Double matchedValue,
        String units,
        String spatialMethod,
        String temporalMethod,
        String matchQuality,
        Double spatialDistanceKm,
        Double temporalOffsetHours,
        Instant envValidTimeUtc,
        boolean isSynthetic
    ) {}
}
