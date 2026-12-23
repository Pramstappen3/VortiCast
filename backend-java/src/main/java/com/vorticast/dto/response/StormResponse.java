package com.vorticast.dto.response;

import com.vorticast.entity.Storm;
import com.vorticast.repository.StormPeak;
import java.time.Instant;

public record StormResponse(
    Integer id,
    String externalId,
    String name,
    String basin,
    Instant startTime,
    Instant endTime,
    String dataSource,
    Double maxWindSpeedKts,
    Double minCentralPressureMb,
    Instant createdAt,
    Instant updatedAt
) {
    /** {@code peak} is null for a storm without observations. */
    public static StormResponse from(Storm s, StormPeak peak) {
        return new StormResponse(
            s.getId(),
            s.getExternalId(),
            s.getName(),
            s.getBasin(),
            s.getStartTime(),
            s.getEndTime(),
            s.getDataSource(),
            peak != null ? peak.maxWindSpeedKts() : null,
            peak != null ? peak.minCentralPressureMb() : null,
            s.getCreatedAt(),
            s.getUpdatedAt()
        );
    }
}

