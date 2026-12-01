package com.vorticast.dto.response;

import com.vorticast.entity.Storm;
import java.time.Instant;

public record StormResponse(
    Integer id,
    String externalId,
    String name,
    String basin,
    Instant startTime,
    Instant endTime,
    String dataSource,
    Instant createdAt,
    Instant updatedAt
) {
    public static StormResponse from(Storm s) {
        return new StormResponse(
            s.getId(),
            s.getExternalId(),
            s.getName(),
            s.getBasin(),
            s.getStartTime(),
            s.getEndTime(),
            s.getDataSource(),
            s.getCreatedAt(),
            s.getUpdatedAt()
        );
    }
}

