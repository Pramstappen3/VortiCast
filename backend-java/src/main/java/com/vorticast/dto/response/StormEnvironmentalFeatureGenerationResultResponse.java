package com.vorticast.dto.response;

import java.time.Instant;

public record StormEnvironmentalFeatureGenerationResultResponse(
    Integer runId,
    Integer stormId,
    String stormExternalId,
    String featureVersion,
    boolean historicalAsOfMode,
    boolean allowSynthetic,
    String status,
    int observationsEvaluated,
    int featuresInserted,
    int featuresUpdated,
    int featuresRejected,
    int completeCount,
    int partialCount,
    int unavailableCount,
    int futureObservationsRejected,
    Instant completedAtUtc
) {}
