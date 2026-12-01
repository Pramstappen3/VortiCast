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
import java.util.List;
import java.util.Map;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(
    name = "model_evaluations",
    indexes = {
        @Index(name = "ix_model_evaluations_model_name", columnList = "model_name"),
        @Index(name = "ix_model_evaluations_evaluated_at_utc", columnList = "evaluated_at_utc"),
        @Index(name = "idx_model_eval_name_time", columnList = "model_name, evaluated_at_utc")
    }
)
public class ModelEvaluation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(name = "evaluation_id", length = 64, nullable = false, unique = true)
    private String evaluationId;

    @Column(name = "model_name", length = 64, nullable = false)
    private String modelName;

    @Column(name = "model_version", length = 32, nullable = false)
    private String modelVersion;

    @Column(name = "evaluated_at_utc", nullable = false)
    private Instant evaluatedAtUtc;

    @Column(name = "dataset_name", length = 128, nullable = false)
    private String datasetName;

    @Column(name = "dataset_version", length = 64)
    private String datasetVersion;

    @Column(name = "dataset_split", length = 32, nullable = false)
    private String datasetSplit = "test";

    @Column(name = "evaluation_method", length = 128, nullable = false)
    private String evaluationMethod;

    @Column(name = "forecast_horizon_hours", nullable = false)
    private Integer forecastHorizonHours = 24;

    @Column(name = "track_sample_count", nullable = false)
    private Integer trackSampleCount = 0;

    @Column(name = "intensity_sample_count", nullable = false)
    private Integer intensitySampleCount = 0;

    @Column(name = "track_mean_error_km")
    private Double trackMeanErrorKm;

    @Column(name = "track_median_error_km")
    private Double trackMedianErrorKm;

    @Column(name = "track_max_error_km")
    private Double trackMaxErrorKm;

    @Column(name = "latitude_mae_deg")
    private Double latitudeMaeDeg;

    @Column(name = "longitude_mae_deg")
    private Double longitudeMaeDeg;

    @Column(name = "wind_mae_kts")
    private Double windMaeKts;

    @Column(name = "wind_rmse_kts")
    private Double windRmseKts;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "limitations", columnDefinition = "jsonb", nullable = false)
    private List<String> limitations = List.of();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "additional_metadata", columnDefinition = "jsonb")
    private Map<String, Object> additionalMetadata;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (this.createdAt == null) this.createdAt = Instant.now();
    }

    public Integer getId() { return id; }
    public String getEvaluationId() { return evaluationId; }
    public void setEvaluationId(String evaluationId) { this.evaluationId = evaluationId; }
    public String getModelName() { return modelName; }
    public void setModelName(String modelName) { this.modelName = modelName; }
    public String getModelVersion() { return modelVersion; }
    public void setModelVersion(String modelVersion) { this.modelVersion = modelVersion; }
    public Instant getEvaluatedAtUtc() { return evaluatedAtUtc; }
    public void setEvaluatedAtUtc(Instant evaluatedAtUtc) { this.evaluatedAtUtc = evaluatedAtUtc; }
    public String getDatasetName() { return datasetName; }
    public void setDatasetName(String datasetName) { this.datasetName = datasetName; }
    public String getDatasetVersion() { return datasetVersion; }
    public void setDatasetVersion(String datasetVersion) { this.datasetVersion = datasetVersion; }
    public String getDatasetSplit() { return datasetSplit; }
    public void setDatasetSplit(String datasetSplit) { this.datasetSplit = datasetSplit; }
    public String getEvaluationMethod() { return evaluationMethod; }
    public void setEvaluationMethod(String evaluationMethod) { this.evaluationMethod = evaluationMethod; }
    public Integer getForecastHorizonHours() { return forecastHorizonHours; }
    public void setForecastHorizonHours(Integer forecastHorizonHours) { this.forecastHorizonHours = forecastHorizonHours; }
    public Integer getTrackSampleCount() { return trackSampleCount; }
    public void setTrackSampleCount(Integer trackSampleCount) { this.trackSampleCount = trackSampleCount; }
    public Integer getIntensitySampleCount() { return intensitySampleCount; }
    public void setIntensitySampleCount(Integer intensitySampleCount) { this.intensitySampleCount = intensitySampleCount; }
    public Double getTrackMeanErrorKm() { return trackMeanErrorKm; }
    public void setTrackMeanErrorKm(Double trackMeanErrorKm) { this.trackMeanErrorKm = trackMeanErrorKm; }
    public Double getTrackMedianErrorKm() { return trackMedianErrorKm; }
    public void setTrackMedianErrorKm(Double trackMedianErrorKm) { this.trackMedianErrorKm = trackMedianErrorKm; }
    public Double getTrackMaxErrorKm() { return trackMaxErrorKm; }
    public void setTrackMaxErrorKm(Double trackMaxErrorKm) { this.trackMaxErrorKm = trackMaxErrorKm; }
    public Double getLatitudeMaeDeg() { return latitudeMaeDeg; }
    public void setLatitudeMaeDeg(Double latitudeMaeDeg) { this.latitudeMaeDeg = latitudeMaeDeg; }
    public Double getLongitudeMaeDeg() { return longitudeMaeDeg; }
    public void setLongitudeMaeDeg(Double longitudeMaeDeg) { this.longitudeMaeDeg = longitudeMaeDeg; }
    public Double getWindMaeKts() { return windMaeKts; }
    public void setWindMaeKts(Double windMaeKts) { this.windMaeKts = windMaeKts; }
    public Double getWindRmseKts() { return windRmseKts; }
    public void setWindRmseKts(Double windRmseKts) { this.windRmseKts = windRmseKts; }
    public List<String> getLimitations() { return limitations; }
    public void setLimitations(List<String> limitations) { this.limitations = limitations; }
    public Map<String, Object> getAdditionalMetadata() { return additionalMetadata; }
    public void setAdditionalMetadata(Map<String, Object> additionalMetadata) { this.additionalMetadata = additionalMetadata; }
    public Instant getCreatedAt() { return createdAt; }
}

