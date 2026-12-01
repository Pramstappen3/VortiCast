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
    name = "storm_environmental_feature_runs",
    indexes = {
        @Index(name = "ix_sefr_storm_id", columnList = "storm_id"),
        @Index(name = "ix_sefr_started_at", columnList = "started_at_utc")
    }
)
public class StormEnvironmentalFeatureRun {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "storm_id", nullable = false, foreignKey = @ForeignKey(name = "fk_sefr_storm"))
    private Storm storm;

    @Column(name = "feature_version", length = 32, nullable = false)
    private String featureVersion = "1.0.0";

    @Column(name = "historical_as_of_mode", nullable = false)
    private Boolean historicalAsOfMode = Boolean.TRUE;

    @Column(name = "allow_synthetic", nullable = false)
    private Boolean allowSynthetic = Boolean.FALSE;

    @Column(name = "status", length = 32, nullable = false)
    private String status = "RUNNING";

    @Column(name = "observations_evaluated", nullable = false)
    private Integer observationsEvaluated = 0;

    @Column(name = "features_inserted", nullable = false)
    private Integer featuresInserted = 0;

    @Column(name = "features_updated", nullable = false)
    private Integer featuresUpdated = 0;

    @Column(name = "features_rejected", nullable = false)
    private Integer featuresRejected = 0;

    @Column(name = "error_summary", columnDefinition = "TEXT")
    private String errorSummary;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "metadata", columnDefinition = "jsonb", nullable = false)
    private Map<String, Object> metadata = Map.of();

    @Column(name = "started_at_utc", nullable = false)
    private Instant startedAtUtc;

    @Column(name = "completed_at_utc")
    private Instant completedAtUtc;

    @PrePersist
    void onCreate() {
        if (startedAtUtc == null) startedAtUtc = Instant.now();
        if (status == null) status = "RUNNING";
        if (featureVersion == null) featureVersion = "1.0.0";
        if (historicalAsOfMode == null) historicalAsOfMode = Boolean.TRUE;
        if (allowSynthetic == null) allowSynthetic = Boolean.FALSE;
        if (metadata == null) metadata = Map.of();
    }

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }

    public Storm getStorm() { return storm; }
    public void setStorm(Storm storm) { this.storm = storm; }

    public String getFeatureVersion() { return featureVersion; }
    public void setFeatureVersion(String featureVersion) { this.featureVersion = featureVersion; }

    public Boolean getHistoricalAsOfMode() { return historicalAsOfMode; }
    public void setHistoricalAsOfMode(Boolean historicalAsOfMode) { this.historicalAsOfMode = historicalAsOfMode; }

    public Boolean getAllowSynthetic() { return allowSynthetic; }
    public void setAllowSynthetic(Boolean allowSynthetic) { this.allowSynthetic = allowSynthetic; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public Integer getObservationsEvaluated() { return observationsEvaluated; }
    public void setObservationsEvaluated(Integer observationsEvaluated) { this.observationsEvaluated = observationsEvaluated; }

    public Integer getFeaturesInserted() { return featuresInserted; }
    public void setFeaturesInserted(Integer featuresInserted) { this.featuresInserted = featuresInserted; }

    public Integer getFeaturesUpdated() { return featuresUpdated; }
    public void setFeaturesUpdated(Integer featuresUpdated) { this.featuresUpdated = featuresUpdated; }

    public Integer getFeaturesRejected() { return featuresRejected; }
    public void setFeaturesRejected(Integer featuresRejected) { this.featuresRejected = featuresRejected; }

    public String getErrorSummary() { return errorSummary; }
    public void setErrorSummary(String errorSummary) { this.errorSummary = errorSummary; }

    public Map<String, Object> getMetadata() { return metadata; }
    public void setMetadata(Map<String, Object> metadata) { this.metadata = metadata; }

    public Instant getStartedAtUtc() { return startedAtUtc; }
    public void setStartedAtUtc(Instant startedAtUtc) { this.startedAtUtc = startedAtUtc; }

    public Instant getCompletedAtUtc() { return completedAtUtc; }
    public void setCompletedAtUtc(Instant completedAtUtc) { this.completedAtUtc = completedAtUtc; }
}
