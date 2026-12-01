package com.vorticast.dto.response;

import java.time.Instant;

public record EnvironmentalIngestionResultResponse(
    Integer runId,
    Integer datasetId,
    String datasetKey,
    String status,
    int recordsInserted,
    int recordsUpdated,
    int recordsRejected,
    Instant completedAtUtc
) {}
