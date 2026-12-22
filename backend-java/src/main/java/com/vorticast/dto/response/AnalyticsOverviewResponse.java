package com.vorticast.dto.response;

import java.time.Instant;
import java.util.List;

public record AnalyticsOverviewResponse(
    long totalCyclones,
    long totalObservations,
    long cyclonesWithSufficientObservations,
    Instant firstObservationUtc,
    Instant lastObservationUtc,
    Double maxRecordedWindKts,
    String maxRecordedWindStorm,
    Double minRecordedWindKts,
    Double avgRecordedWindKts,
    String windSpeedUnit,
    List<String> limitations
) {}

