package com.vorticast.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Map;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(
    name = "environmental_ingestion_runs",
    indexes = {
        @Index(name = "ix_env_runs_dataset_key", columnList = "dataset_key"),
        @Index(name = "ix_env_runs_started_at", columnList = "started_at_utc")
    }
)
public class EnvironmentalIngestionRun {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "dataset_id", foreignKey = @ForeignKey(name = "fk_env_runs_dataset"))
    private EnvironmentalDataset dataset;

    @Column(name = "dataset_key", length = 128, nullable = false)
    private String datasetKey;

    @Column(name = "source_name", length = 64, nullable = false)
    private String sourceName;

    @Column(name = "status", length = 32, nullable = false)
    private String status = "RUNNING";

    @Column(name = "started_at_utc", nullable = false)
    private Instant startedAtUtc;

    @Column(name = "completed_at_utc")
    private Instant completedAtUtc;

    @Column(name = "records_inserted", nullable = false)
    private Integer recordsInserted = 0;

    @Column(name = "records_updated", nullable = false)
    private Integer recordsUpdated = 0;

    @Column(name = "records_rejected", nullable = false)
    private Integer recordsRejected = 0;

    @Column(name = "error_summary", columnDefinition = "TEXT")
    private String errorSummary;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "metadata", columnDefinition = "jsonb", nullable = false)
    private Map<String, Object> metadata = Map.of();

    @PrePersist
    void onCreate() {
        if (startedAtUtc == null) startedAtUtc = Instant.now();
        if (status == null) status = "RUNNING";
        if (metadata == null) metadata = Map.of();
    }

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }

    public EnvironmentalDataset getDataset() { return dataset; }
    public void setDataset(EnvironmentalDataset dataset) { this.dataset = dataset; }

    public String getDatasetKey() { return datasetKey; }
    public void setDatasetKey(String datasetKey) { this.datasetKey = datasetKey; }

    public String getSourceName() { return sourceName; }
    public void setSourceName(String sourceName) { this.sourceName = sourceName; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public Instant getStartedAtUtc() { return startedAtUtc; }
    public void setStartedAtUtc(Instant startedAtUtc) { this.startedAtUtc = startedAtUtc; }

    public Instant getCompletedAtUtc() { return completedAtUtc; }
    public void setCompletedAtUtc(Instant completedAtUtc) { this.completedAtUtc = completedAtUtc; }

    public Integer getRecordsInserted() { return recordsInserted; }
    public void setRecordsInserted(Integer recordsInserted) { this.recordsInserted = recordsInserted; }

    public Integer getRecordsUpdated() { return recordsUpdated; }
    public void setRecordsUpdated(Integer recordsUpdated) { this.recordsUpdated = recordsUpdated; }

    public Integer getRecordsRejected() { return recordsRejected; }
    public void setRecordsRejected(Integer recordsRejected) { this.recordsRejected = recordsRejected; }

    public String getErrorSummary() { return errorSummary; }
    public void setErrorSummary(String errorSummary) { this.errorSummary = errorSummary; }

    public Map<String, Object> getMetadata() { return metadata; }
    public void setMetadata(Map<String, Object> metadata) { this.metadata = metadata; }
}
