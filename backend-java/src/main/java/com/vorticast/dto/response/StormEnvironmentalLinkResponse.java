package com.vorticast.dto.response;

import com.vorticast.entity.StormEnvironmentalLink;
import java.time.Instant;
import java.util.Map;

public record StormEnvironmentalLinkResponse(
    Integer id,
    Integer stormId,
    Integer stormObservationId,
    Instant stormObservationTimeUtc,
    Double stormLatitude,
    Double stormLongitude,
    Integer datasetId,
    String datasetKey,
    String datasetType,
    String variableName,
    Integer environmentalObservationId,
    Double matchedValue,
    String units,
    String spatialMethod,
    String temporalMethod,
    String matchQuality,
    Double spatialDistanceKm,
    Double temporalOffsetHours,
    Long temporalOffsetSeconds,
    Instant envValidTimeUtc,
    Double envLatitude,
    Double envLongitude,
    Boolean isSynthetic,
    Boolean historicalAsOfMode,
    String mappingAlgorithmVersion,
    Map<String, Object> provenance,
    Instant calculatedAtUtc
) {
    public static StormEnvironmentalLinkResponse from(StormEnvironmentalLink link) {
        return new StormEnvironmentalLinkResponse(
            link.getId(),
            link.getStorm().getId(),
            link.getStormObservation().getId(),
            link.getStormObservation().getTimestampUtc(),
            link.getStormObservation().getLatitude(),
            link.getStormObservation().getLongitude(),
            link.getDataset().getId(),
            link.getDataset().getDatasetKey(),
            link.getDatasetType(),
            link.getVariableName(),
            link.getEnvironmentalObservation() != null ? link.getEnvironmentalObservation().getId() : null,
            link.getMatchedValue(),
            link.getUnits(),
            link.getSpatialMethod(),
            link.getTemporalMethod(),
            link.getMatchQuality(),
            link.getSpatialDistanceKm(),
            link.getTemporalOffsetHours(),
            link.getTemporalOffsetSeconds(),
            link.getEnvValidTimeUtc(),
            link.getEnvLatitude(),
            link.getEnvLongitude(),
            link.getIsSynthetic(),
            link.getHistoricalAsOfMode(),
            link.getMappingAlgorithmVersion(),
            link.getProvenance(),
            link.getCalculatedAtUtc()
        );
    }
}
