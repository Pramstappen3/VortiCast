package com.vorticast.dto.response;

import java.util.List;
import java.util.Map;

public record CycloneEnvironmentalAnalyticsResponse(
    Integer stormId,
    String externalId,
    String name,
    String basin,
    long totalStormObservations,
    long usableFeatureRecords,
    Double observationCoverageRatio,
    boolean includesSynthetic,
    boolean hasRecords,
    CycloneVariableSummary sst,
    CycloneVariableSummary tchp,
    Map<String, Long> completenessBreakdown,
    long historicalAsOfCount,
    long nonHistoricalCount,
    List<String> limitations
) {
    public record CycloneVariableSummary(
        String units,
        long availableCount,
        long unavailableCount,
        Double min,
        Double max,
        Double average,
        Map<String, Long> qualityBreakdown
    ) {}
}
