package com.vorticast.dto.response;

import java.util.List;

public record CycloneIntensitySummaryResponse(
    String windSpeedUnit,
    long validWindObservations,
    Double maxWindKts,
    Double minWindKts,
    Double avgWindKts,
    List<StormPeakIntensity> storms,
    List<String> limitations
) {
    public record StormPeakIntensity(
        Integer stormId,
        String externalId,
        String name,
        String basin,
        Double maxWindKts,
        Double avgWindKts,
        Double minPressureMb,
        long observationCount
    ) {}
}

