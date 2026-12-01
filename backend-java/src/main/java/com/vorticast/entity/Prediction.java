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
    name = "predictions",
    indexes = {
        @Index(name = "idx_pred_storm_horizon_time", columnList = "storm_id, forecast_horizon_hours, created_at"),
        @Index(name = "ix_predictions_storm_id", columnList = "storm_id"),
        @Index(name = "ix_predictions_issued_at_utc", columnList = "issued_at_utc"),
        @Index(name = "ix_predictions_valid_at_utc", columnList = "valid_at_utc"),
        @Index(name = "ix_predictions_forecast_horizon_hours", columnList = "forecast_horizon_hours"),
        @Index(name = "ix_predictions_created_at", columnList = "created_at")
    }
)
public class Prediction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "storm_id", nullable = false, foreignKey = @ForeignKey(name = "fk_predictions_storm"))
    private Storm storm;

    @Column(name = "issued_at_utc", nullable = false)
    private Instant issuedAtUtc;

    @Column(name = "valid_at_utc", nullable = false)
    private Instant validAtUtc;

    @Column(name = "forecast_horizon_hours", nullable = false)
    private Integer forecastHorizonHours;

    @Column(name = "predicted_latitude")
    private Double predictedLatitude;

    @Column(name = "predicted_longitude")
    private Double predictedLongitude;

    @Column(name = "predicted_wind_speed_kts")
    private Double predictedWindSpeedKts;

    @Column(name = "wind_speed_unit", length = 16, nullable = false)
    private String windSpeedUnit = "knots";

    @Column(name = "model_name", length = 64, nullable = false)
    private String modelName;

    @Column(name = "model_version", length = 32, nullable = false)
    private String modelVersion;

    @Column(name = "intensity_model_name", length = 64)
    private String intensityModelName;

    @Column(name = "intensity_model_version", length = 32)
    private String intensityModelVersion;

    @Column(name = "input_snapshot_id", length = 128, nullable = false)
    private String inputSnapshotId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "evaluation_metadata", columnDefinition = "jsonb")
    private Map<String, Object> evaluationMetadata;

    @Column(name = "status", length = 32, nullable = false)
    private String status = "completed";

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (this.createdAt == null) this.createdAt = Instant.now();
    }

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }
    public Storm getStorm() { return storm; }
    public void setStorm(Storm storm) { this.storm = storm; }
    public Instant getIssuedAtUtc() { return issuedAtUtc; }
    public void setIssuedAtUtc(Instant issuedAtUtc) { this.issuedAtUtc = issuedAtUtc; }
    public Instant getValidAtUtc() { return validAtUtc; }
    public void setValidAtUtc(Instant validAtUtc) { this.validAtUtc = validAtUtc; }
    public Integer getForecastHorizonHours() { return forecastHorizonHours; }
    public void setForecastHorizonHours(Integer forecastHorizonHours) { this.forecastHorizonHours = forecastHorizonHours; }
    public Double getPredictedLatitude() { return predictedLatitude; }
    public void setPredictedLatitude(Double predictedLatitude) { this.predictedLatitude = predictedLatitude; }
    public Double getPredictedLongitude() { return predictedLongitude; }
    public void setPredictedLongitude(Double predictedLongitude) { this.predictedLongitude = predictedLongitude; }
    public Double getPredictedWindSpeedKts() { return predictedWindSpeedKts; }
    public void setPredictedWindSpeedKts(Double predictedWindSpeedKts) { this.predictedWindSpeedKts = predictedWindSpeedKts; }
    public String getWindSpeedUnit() { return windSpeedUnit; }
    public void setWindSpeedUnit(String windSpeedUnit) { this.windSpeedUnit = windSpeedUnit; }
    public String getModelName() { return modelName; }
    public void setModelName(String modelName) { this.modelName = modelName; }
    public String getModelVersion() { return modelVersion; }
    public void setModelVersion(String modelVersion) { this.modelVersion = modelVersion; }
    public String getIntensityModelName() { return intensityModelName; }
    public void setIntensityModelName(String intensityModelName) { this.intensityModelName = intensityModelName; }
    public String getIntensityModelVersion() { return intensityModelVersion; }
    public void setIntensityModelVersion(String intensityModelVersion) { this.intensityModelVersion = intensityModelVersion; }
    public String getInputSnapshotId() { return inputSnapshotId; }
    public void setInputSnapshotId(String inputSnapshotId) { this.inputSnapshotId = inputSnapshotId; }
    public Map<String, Object> getEvaluationMetadata() { return evaluationMetadata; }
    public void setEvaluationMetadata(Map<String, Object> evaluationMetadata) { this.evaluationMetadata = evaluationMetadata; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Instant getCreatedAt() { return createdAt; }
}

