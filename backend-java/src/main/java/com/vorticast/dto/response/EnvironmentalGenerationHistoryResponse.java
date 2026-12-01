package com.vorticast.dto.response;

import java.time.Instant;
import java.util.List;

public record EnvironmentalGenerationHistoryResponse(
    long total,
    int page,
    int size,
    boolean includesSynthetic,
    List<GenerationHistoryItem> items,
    List<String> limitations
) {
    public record GenerationHistoryItem(
        Integer runId,
        Integer stormId,
        String stormExternalId,
        String stormName,
        String featureVersion,
        boolean historicalAsOfMode,
        boolean allowSynthetic,
        String status,
        int observationsEvaluated,
        int featuresInserted,
        int featuresUpdated,
        int featuresRejected,
        String errorSummary,
        Instant startedAtUtc,
        Instant completedAtUtc
    ) {}
}
