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
import java.util.List;
import java.util.Map;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(
    name = "prediction_explanations",
    indexes = {
        @Index(name = "ix_prediction_explanations_current_prediction_id", columnList = "current_prediction_id"),
        @Index(name = "ix_prediction_explanations_previous_prediction_id", columnList = "previous_prediction_id"),
        @Index(name = "ix_prediction_explanations_created_at", columnList = "created_at")
    }
)
public class PredictionExplanation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "current_prediction_id", nullable = false, foreignKey = @ForeignKey(name = "fk_explanations_current_pred"))
    private Prediction currentPrediction;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "previous_prediction_id", nullable = false, foreignKey = @ForeignKey(name = "fk_explanations_previous_pred"))
    private Prediction previousPrediction;

    @Column(name = "track_shift_km")
    private Double trackShiftKm;

    @Column(name = "wind_speed_change_kts")
    private Double windSpeedChangeKts;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "variables_changed", columnDefinition = "jsonb", nullable = false)
    private List<String> variablesChanged = List.of();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "measured_differences", columnDefinition = "jsonb", nullable = false)
    private Map<String, Object> measuredDifferences = Map.of();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "identified_input_changes", columnDefinition = "jsonb", nullable = false)
    private Map<String, Object> identifiedInputChanges = Map.of();

    @Column(name = "model_version_changed", nullable = false)
    private Boolean modelVersionChanged = false;

    @Column(name = "previous_model_version", length = 32)
    private String previousModelVersion;

    @Column(name = "current_model_version", length = 32)
    private String currentModelVersion;

    @Column(name = "explanation_method", length = 64, nullable = false)
    private String explanationMethod = "METRIC_DIFFERENCING_AND_PROVENANCE";

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "evidence", columnDefinition = "jsonb", nullable = false)
    private List<Map<String, Object>> evidence = List.of();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "limitations", columnDefinition = "jsonb", nullable = false)
    private List<String> limitations = List.of();

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (this.createdAt == null) this.createdAt = Instant.now();
    }

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }
    public Prediction getCurrentPrediction() { return currentPrediction; }
    public void setCurrentPrediction(Prediction currentPrediction) { this.currentPrediction = currentPrediction; }
    public Prediction getPreviousPrediction() { return previousPrediction; }
    public void setPreviousPrediction(Prediction previousPrediction) { this.previousPrediction = previousPrediction; }
    public Double getTrackShiftKm() { return trackShiftKm; }
    public void setTrackShiftKm(Double trackShiftKm) { this.trackShiftKm = trackShiftKm; }
    public Double getWindSpeedChangeKts() { return windSpeedChangeKts; }
    public void setWindSpeedChangeKts(Double windSpeedChangeKts) { this.windSpeedChangeKts = windSpeedChangeKts; }
    public List<String> getVariablesChanged() { return variablesChanged; }
    public void setVariablesChanged(List<String> variablesChanged) { this.variablesChanged = variablesChanged; }
    public Map<String, Object> getMeasuredDifferences() { return measuredDifferences; }
    public void setMeasuredDifferences(Map<String, Object> measuredDifferences) { this.measuredDifferences = measuredDifferences; }
    public Map<String, Object> getIdentifiedInputChanges() { return identifiedInputChanges; }
    public void setIdentifiedInputChanges(Map<String, Object> identifiedInputChanges) { this.identifiedInputChanges = identifiedInputChanges; }
    public Boolean getModelVersionChanged() { return modelVersionChanged; }
    public void setModelVersionChanged(Boolean modelVersionChanged) { this.modelVersionChanged = modelVersionChanged; }
    public String getPreviousModelVersion() { return previousModelVersion; }
    public void setPreviousModelVersion(String previousModelVersion) { this.previousModelVersion = previousModelVersion; }
    public String getCurrentModelVersion() { return currentModelVersion; }
    public void setCurrentModelVersion(String currentModelVersion) { this.currentModelVersion = currentModelVersion; }
    public String getExplanationMethod() { return explanationMethod; }
    public void setExplanationMethod(String explanationMethod) { this.explanationMethod = explanationMethod; }
    public List<Map<String, Object>> getEvidence() { return evidence; }
    public void setEvidence(List<Map<String, Object>> evidence) { this.evidence = evidence; }
    public List<String> getLimitations() { return limitations; }
    public void setLimitations(List<String> limitations) { this.limitations = limitations; }
    public Instant getCreatedAt() { return createdAt; }
}

