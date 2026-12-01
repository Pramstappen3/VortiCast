package com.vorticast.dto.response;

import java.time.Instant;
import java.util.List;

public record EnvironmentalDatasetCoverageResponse(
    long total,
    int page,
    int size,
    boolean includesSynthetic,
    List<DatasetCoverageItem> items,
    List<String> limitations
) {
    public record DatasetCoverageItem(
        Integer id,
        String datasetKey,
        String datasetType,
        String dataCategory,
        String sourceName,
        String sourceVersion,
        String variableName,
        String units,
        String geographicCoverage,
        Instant coverageStartUtc,
        Instant coverageEndUtc,
        String spatialResolution,
        String temporalResolution,
        long observationCount,
        boolean isSynthetic,
        String checksumSha256
    ) {}
}
