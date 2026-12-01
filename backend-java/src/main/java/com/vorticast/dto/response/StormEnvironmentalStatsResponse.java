package com.vorticast.dto.response;

import java.util.Map;

public record StormEnvironmentalStatsResponse(
    Integer stormId,
    long totalStormObservations,
    long totalLinks,
    Map<String, TypeCoverageStats> coverageByType
) {
    public record TypeCoverageStats(
        long totalLinks,
        long exactCount,
        long interpolatedCount,
        long approximateCount,
        long unavailableCount,
        Double coverageRatio,
        Double meanDistanceKm,
        Double meanAbsTimeOffsetHours
    ) {}
}
