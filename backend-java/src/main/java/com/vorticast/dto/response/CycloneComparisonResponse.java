package com.vorticast.dto.response;

import java.util.List;

public record CycloneComparisonResponse(
    List<ComparedCycloneItem> cyclones,
    List<String> limitations
) {
    public record ComparedCycloneItem(
        Integer stormId,
        String externalId,
        String name,
        String basin,
        long observationCount,
        Double durationHours,
        Double trackDisplacementKm,
        Double maxWindKts,
        Double avgWindKts,
        Double minPressureMb,
        String windSpeedUnit,
        String pressureUnit
    ) {}
}

