package com.vorticast.dto.response;

import com.vorticast.entity.Observation;
import java.time.Instant;

public record ObservationResponse(
    Integer id,
    Integer stormId,
    Instant timestampUtc,
    Double latitude,
    Double longitude,
    Double windSpeedKts,
    String windSpeedUnit,
    Double centralPressureMb,
    String pressureUnit,
    String dataSource,
    String sourceRecordId,
    String qualityIndicator,
    Instant createdAt
) {
    public static ObservationResponse from(Observation o) {
        return new ObservationResponse(
            o.getId(),
            o.getStorm().getId(),
            o.getTimestampUtc(),
            o.getLatitude(),
            o.getLongitude(),
            o.getWindSpeedKts(),
            o.getWindSpeedUnit(),
            o.getCentralPressureMb(),
            o.getPressureUnit(),
            o.getDataSource(),
            o.getSourceRecordId(),
            o.getQualityIndicator(),
            o.getCreatedAt()
        );
    }
}

