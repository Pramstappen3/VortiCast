package com.vorticast.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import java.util.Map;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(
    name = "model_training_runs",
    uniqueConstraints = {
        @UniqueConstraint(name = "uq_model_training_runs_run_id", columnNames = {"run_id"})
    },
    indexes = {
        @Index(name = "ix_mtr_status", columnList = "status"),
        @Index(name = "ix_mtr_model_ver", columnList = "model_family, model_version"),
        @Index(name = "ix_mtr_started_at", columnList = "started_at_utc")
    }
)
public class ModelTrainingRun {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(name = "run_id", length = 128, nullable = false)
    private String runId;

    @Column(name = "model_family", length = 64, nullable = false)
    private String modelFamily;

    @Column(name = "model_version", length = 32, nullable = false)
    private String modelVersion;

    @Column(name = "status", length = 32, nullable = false)
    private String status = "RUNNING";

    @Column(name = "dataset_name", length = 128, nullable = false)
    private String datasetName;

    @Column(name = "dataset_version", length = 64)
    private String datasetVersion;

    @Column(name = "dataset_sha256", length = 128, nullable = false)
    private String datasetSha256;

    @Column(name = "dataset_row_count", nullable = false)
    private Integer datasetRowCount = 0;

    @Column(name = "storm_count", nullable = false)
    private Integer stormCount = 0;

    @Column(name = "train_storm_count", nullable = false)
    private Integer trainStormCount = 0;

    @Column(name = "val_storm_count", nullable = false)
    private Integer valStormCount = 0;

    @Column(name = "test_storm_count", nullable = false)
    private Integer testStormCount = 0;

    @Column(name = "forecast_horizon_hours", nullable = false)
    private Integer forecastHorizonHours = 24;

    @Column(name = "random_seed", nullable = false)
    private Integer randomSeed = 42;

    @Column(name = "python_version", length = 64)
    private String pythonVersion;

    @Column(name = "git_commit", length = 64)
    private String gitCommit;

    @Column(name = "duration_seconds")
    private Double durationSeconds;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "hyperparameters", columnDefinition = "jsonb", nullable = false)
    private Map<String, Object> hyperparameters = Map.of();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "validation_metrics", columnDefinition = "jsonb", nullable = false)
    private Map<String, Object> validationMetrics = Map.of();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "test_metrics", columnDefinition = "jsonb", nullable = false)
    private Map<String, Object> testMetrics = Map.of();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "split_manifest", columnDefinition = "jsonb", nullable = false)
    private Map<String, Object> splitManifest = Map.of();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "artifact_manifest", columnDefinition = "jsonb", nullable = false)
    private Map<String, Object> artifactManifest = Map.of();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "training_manifest", columnDefinition = "jsonb", nullable = false)
    private Map<String, Object> trainingManifest = Map.of();

    @Column(name = "error_summary", columnDefinition = "TEXT")
    private String errorSummary;

    @Column(name = "started_at_utc", nullable = false)
    private Instant startedAtUtc;

    @Column(name = "completed_at_utc")
    private Instant completedAtUtc;

    @Column(name = "created_at_utc", nullable = false, updatable = false)
    private Instant createdAtUtc;

    @Column(name = "updated_at_utc", nullable = false)
    private Instant updatedAtUtc;

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        if (startedAtUtc == null) startedAtUtc = now;
        if (createdAtUtc == null) createdAtUtc = now;
        if (updatedAtUtc == null) updatedAtUtc = now;
        if (status == null) status = "RUNNING";
        if (hyperparameters == null) hyperparameters = Map.of();
        if (validationMetrics == null) validationMetrics = Map.of();
        if (testMetrics == null) testMetrics = Map.of();
        if (splitManifest == null) splitManifest = Map.of();
        if (artifactManifest == null) artifactManifest = Map.of();
        if (trainingManifest == null) trainingManifest = Map.of();
    }

    @PreUpdate
    void onUpdate() {
        updatedAtUtc = Instant.now();
    }

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }
    public String getRunId() { return runId; }
    public void setRunId(String runId) { this.runId = runId; }
    public String getModelFamily() { return modelFamily; }
    public void setModelFamily(String modelFamily) { this.modelFamily = modelFamily; }
    public String getModelVersion() { return modelVersion; }
    public void setModelVersion(String modelVersion) { this.modelVersion = modelVersion; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getDatasetName() { return datasetName; }
    public void setDatasetName(String datasetName) { this.datasetName = datasetName; }
    public String getDatasetVersion() { return datasetVersion; }
    public void setDatasetVersion(String datasetVersion) { this.datasetVersion = datasetVersion; }
    public String getDatasetSha256() { return datasetSha256; }
    public void setDatasetSha256(String datasetSha256) { this.datasetSha256 = datasetSha256; }
    public Integer getDatasetRowCount() { return datasetRowCount; }
    public void setDatasetRowCount(Integer datasetRowCount) { this.datasetRowCount = datasetRowCount; }
    public Integer getStormCount() { return stormCount; }
    public void setStormCount(Integer stormCount) { this.stormCount = stormCount; }
    public Integer getTrainStormCount() { return trainStormCount; }
    public void setTrainStormCount(Integer trainStormCount) { this.trainStormCount = trainStormCount; }
    public Integer getValStormCount() { return valStormCount; }
    public void setValStormCount(Integer valStormCount) { this.valStormCount = valStormCount; }
    public Integer getTestStormCount() { return testStormCount; }
    public void setTestStormCount(Integer testStormCount) { this.testStormCount = testStormCount; }
    public Integer getForecastHorizonHours() { return forecastHorizonHours; }
    public void setForecastHorizonHours(Integer forecastHorizonHours) { this.forecastHorizonHours = forecastHorizonHours; }
    public Integer getRandomSeed() { return randomSeed; }
    public void setRandomSeed(Integer randomSeed) { this.randomSeed = randomSeed; }
    public String getPythonVersion() { return pythonVersion; }
    public void setPythonVersion(String pythonVersion) { this.pythonVersion = pythonVersion; }
    public String getGitCommit() { return gitCommit; }
    public void setGitCommit(String gitCommit) { this.gitCommit = gitCommit; }
    public Double getDurationSeconds() { return durationSeconds; }
    public void setDurationSeconds(Double durationSeconds) { this.durationSeconds = durationSeconds; }
    public Map<String, Object> getHyperparameters() { return hyperparameters; }
    public void setHyperparameters(Map<String, Object> hyperparameters) { this.hyperparameters = hyperparameters; }
    public Map<String, Object> getValidationMetrics() { return validationMetrics; }
    public void setValidationMetrics(Map<String, Object> validationMetrics) { this.validationMetrics = validationMetrics; }
    public Map<String, Object> getTestMetrics() { return testMetrics; }
    public void setTestMetrics(Map<String, Object> testMetrics) { this.testMetrics = testMetrics; }
    public Map<String, Object> getSplitManifest() { return splitManifest; }
    public void setSplitManifest(Map<String, Object> splitManifest) { this.splitManifest = splitManifest; }
    public Map<String, Object> getArtifactManifest() { return artifactManifest; }
    public void setArtifactManifest(Map<String, Object> artifactManifest) { this.artifactManifest = artifactManifest; }
    public Map<String, Object> getTrainingManifest() { return trainingManifest; }
    public void setTrainingManifest(Map<String, Object> trainingManifest) { this.trainingManifest = trainingManifest; }
    public String getErrorSummary() { return errorSummary; }
    public void setErrorSummary(String errorSummary) { this.errorSummary = errorSummary; }
    public Instant getStartedAtUtc() { return startedAtUtc; }
    public void setStartedAtUtc(Instant startedAtUtc) { this.startedAtUtc = startedAtUtc; }
    public Instant getCompletedAtUtc() { return completedAtUtc; }
    public void setCompletedAtUtc(Instant completedAtUtc) { this.completedAtUtc = completedAtUtc; }
    public Instant getCreatedAtUtc() { return createdAtUtc; }
    public Instant getUpdatedAtUtc() { return updatedAtUtc; }
}
