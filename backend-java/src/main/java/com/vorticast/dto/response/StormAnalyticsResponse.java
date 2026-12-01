package com.vorticast.dto.response;

import java.time.Instant;
import java.util.List;

public record StormAnalyticsResponse(
    Integer stormId,
    String externalId,
    String name,
    String basin,
    int totalObservations,
    Instant startTime,
    Instant endTime,
    Double durationHours,
    Double maxWindSpeedKts,
    Double minCentralPressureMb,
    Double cumulativeDistanceKm,
    Double averageSpeedKmh,
    List<TrackPointDto> track
) {}

