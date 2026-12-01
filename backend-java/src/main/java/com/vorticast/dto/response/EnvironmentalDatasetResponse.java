package com.vorticast.dto.response;

import com.vorticast.entity.EnvironmentalDataset;
import java.time.Instant;

public record EnvironmentalDatasetResponse(
    Integer id,
    String datasetKey,
    String datasetType,
    String dataCategory,
    String sourceName,
    String sourceVersion,
    String variableName,
    String units,
    String spatialResolution,
    String temporalResolution,
    Instant coverageStartUtc,
    Instant coverageEndUtc,
    String geographicCoverage,
    String storageReference,
    String checksumSha256,
    String provenance,
    Boolean isSynthetic,
    Instant createdAtUtc,
    Instant updatedAtUtc
) {
    public static EnvironmentalDatasetResponse from(EnvironmentalDataset d) {
        return new EnvironmentalDatasetResponse(
            d.getId(),
            d.getDatasetKey(),
            d.getDatasetType(),
            d.getDataCategory(),
            d.getSourceName(),
            d.getSourceVersion(),
            d.getVariableName(),
            d.getUnits(),
            d.getSpatialResolution(),
            d.getTemporalResolution(),
            d.getCoverageStartUtc(),
            d.getCoverageEndUtc(),
            d.getGeographicCoverage(),
            d.getStorageReference(),
            d.getChecksumSha256(),
            d.getProvenance(),
            d.getIsSynthetic(),
            d.getCreatedAtUtc(),
            d.getUpdatedAtUtc()
        );
    }
}
