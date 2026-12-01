package com.vorticast.dto.response;

import com.vorticast.entity.StormEnvironmentalFeatureRun;
import java.time.Instant;
import java.util.Map;

public record StormEnvironmentalFeatureRunResponse(
    Integer id,
    Integer stormId,
    String featureVersion,
    Boolean historicalAsOfMode,
    Boolean allowSynthetic,
    String status,
    Integer observationsEvaluated,
    Integer featuresInserted,
    Integer featuresUpdated,
    Integer featuresRejected,
    String errorSummary,
    Map<String, Object> metadata,
    Instant startedAtUtc,
    Instant completedAtUtc
) {
    public static StormEnvironmentalFeatureRunResponse from(StormEnvironmentalFeatureRun r) {
        return new StormEnvironmentalFeatureRunResponse(
            r.getId(),
            r.getStorm().getId(),
            r.getFeatureVersion(),
            r.getHistoricalAsOfMode(),
            r.getAllowSynthetic(),
            r.getStatus(),
            r.getObservationsEvaluated(),
            r.getFeaturesInserted(),
            r.getFeaturesUpdated(),
            r.getFeaturesRejected(),
            r.getErrorSummary(),
            r.getMetadata(),
            r.getStartedAtUtc(),
            r.getCompletedAtUtc()
        );
    }
}
