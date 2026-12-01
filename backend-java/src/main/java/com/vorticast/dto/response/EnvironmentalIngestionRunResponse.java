package com.vorticast.dto.response;

import com.vorticast.entity.EnvironmentalIngestionRun;
import java.time.Instant;
import java.util.Map;

public record EnvironmentalIngestionRunResponse(
    Integer id,
    String datasetKey,
    String sourceName,
    String status,
    Instant startedAtUtc,
    Instant completedAtUtc,
    Integer recordsInserted,
    Integer recordsUpdated,
    Integer recordsRejected,
    String errorSummary,
    Map<String, Object> metadata
) {
    public static EnvironmentalIngestionRunResponse from(EnvironmentalIngestionRun run) {
        return new EnvironmentalIngestionRunResponse(
            run.getId(),
            run.getDatasetKey(),
            run.getSourceName(),
            run.getStatus(),
            run.getStartedAtUtc(),
            run.getCompletedAtUtc(),
            run.getRecordsInserted(),
            run.getRecordsUpdated(),
            run.getRecordsRejected(),
            run.getErrorSummary(),
            run.getMetadata()
        );
    }
}
