package com.vorticast.dto.response;

import java.time.Instant;
import java.util.List;

public record EnvironmentalAnalyticsOverviewResponse(
    long totalDatasets,
    long realDatasets,
    long syntheticDatasets,
    long totalEnvironmentalObservations,
    long realEnvironmentalObservations,
    long syntheticEnvironmentalObservations,
    long totalEngineeredFeatures,
    long realEngineeredFeatures,
    long syntheticEngineeredFeatures,
    long totalFeatureRuns,
    long completedFeatureRuns,
    long failedFeatureRuns,
    long totalIngestionRuns,
    long successfulIngestionRuns,
    long failedIngestionRuns,
    Instant latestIngestionTimestampUtc,
    Instant latestFeatureGenerationTimestampUtc,
    boolean includesSynthetic,
    List<String> limitations
) {}
