package com.vorticast.dto.response;

import com.vorticast.entity.DataIngestionRun;
import java.time.Instant;
import java.util.Map;

public record DataIngestionRunResponse(
    Integer id,
    String sourceName,
    String datasetVersion,
    String datasetChecksumSha256,
    Instant startedAtUtc,
    Instant completedAtUtc,
    String status,
    Integer stormsUpserted,
    Integer observationsInserted,
    Integer observationsUpdated,
    Integer rowsRejected,
    String errorSummary,
    Map<String, Object> metadata
) {
    public static DataIngestionRunResponse from(DataIngestionRun run) {
        return new DataIngestionRunResponse(
            run.getId(),
            run.getSourceName(),
            run.getDatasetVersion(),
            run.getDatasetChecksumSha256(),
            run.getStartedAtUtc(),
            run.getCompletedAtUtc(),
            run.getStatus(),
            run.getStormsUpserted(),
            run.getObservationsInserted(),
            run.getObservationsUpdated(),
            run.getRowsRejected(),
            run.getErrorSummary(),
            run.getMetadata()
        );
    }
}
