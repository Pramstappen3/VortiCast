package com.vorticast.dto.response;

import java.time.Instant;

public record StormIngestionResultResponse(
    Integer ingestionRunId,
    String sourceName,
    String datasetVersion,
    String status,
    int stormsUpserted,
    int observationsInserted,
    int observationsUpdated,
    int rowsRejected,
    Instant completedAtUtc
) {}
