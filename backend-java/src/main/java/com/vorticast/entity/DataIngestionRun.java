package com.vorticast.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Map;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(
    name = "data_ingestion_runs",
    indexes = {
        @Index(name = "ix_data_ingestion_runs_source_name", columnList = "source_name"),
        @Index(name = "ix_data_ingestion_runs_started_at_utc", columnList = "started_at_utc")
    }
)
public class DataIngestionRun {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(name = "source_name", length = 64, nullable = false)
    private String sourceName;

    @Column(name = "dataset_version", length = 64)
    private String datasetVersion;

    @Column(name = "dataset_checksum_sha256", length = 128)
    private String datasetChecksumSha256;

    @Column(name = "started_at_utc", nullable = false)
    private Instant startedAtUtc;

    @Column(name = "completed_at_utc")
    private Instant completedAtUtc;

    @Column(name = "status", length = 32, nullable = false)
    private String status = "RUNNING";

    @Column(name = "storms_upserted", nullable = false)
    private Integer stormsUpserted = 0;

    @Column(name = "observations_inserted", nullable = false)
    private Integer observationsInserted = 0;

    @Column(name = "observations_updated", nullable = false)
    private Integer observationsUpdated = 0;

    @Column(name = "rows_rejected", nullable = false)
    private Integer rowsRejected = 0;

    @Column(name = "error_summary", columnDefinition = "TEXT")
    private String errorSummary;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "metadata", columnDefinition = "jsonb", nullable = false)
    private Map<String, Object> metadata = Map.of();

    @PrePersist
    void onCreate() {
        if (startedAtUtc == null) {
            startedAtUtc = Instant.now();
        }
        if (status == null) {
            status = "RUNNING";
        }
        if (metadata == null) {
            metadata = Map.of();
        }
    }

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }

    public String getSourceName() { return sourceName; }
    public void setSourceName(String sourceName) { this.sourceName = sourceName; }

    public String getDatasetVersion() { return datasetVersion; }
    public void setDatasetVersion(String datasetVersion) { this.datasetVersion = datasetVersion; }

    public String getDatasetChecksumSha256() { return datasetChecksumSha256; }
    public void setDatasetChecksumSha256(String datasetChecksumSha256) { this.datasetChecksumSha256 = datasetChecksumSha256; }

    public Instant getStartedAtUtc() { return startedAtUtc; }
    public void setStartedAtUtc(Instant startedAtUtc) { this.startedAtUtc = startedAtUtc; }

    public Instant getCompletedAtUtc() { return completedAtUtc; }
    public void setCompletedAtUtc(Instant completedAtUtc) { this.completedAtUtc = completedAtUtc; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public Integer getStormsUpserted() { return stormsUpserted; }
    public void setStormsUpserted(Integer stormsUpserted) { this.stormsUpserted = stormsUpserted; }

    public Integer getObservationsInserted() { return observationsInserted; }
    public void setObservationsInserted(Integer observationsInserted) { this.observationsInserted = observationsInserted; }

    public Integer getObservationsUpdated() { return observationsUpdated; }
    public void setObservationsUpdated(Integer observationsUpdated) { this.observationsUpdated = observationsUpdated; }

    public Integer getRowsRejected() { return rowsRejected; }
    public void setRowsRejected(Integer rowsRejected) { this.rowsRejected = rowsRejected; }

    public String getErrorSummary() { return errorSummary; }
    public void setErrorSummary(String errorSummary) { this.errorSummary = errorSummary; }

    public Map<String, Object> getMetadata() { return metadata; }
    public void setMetadata(Map<String, Object> metadata) { this.metadata = metadata; }
}
