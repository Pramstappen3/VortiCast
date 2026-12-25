package com.vorticast.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "satellite_analysis_records")
public class SatelliteAnalysisRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "satellite_image_id", nullable = false)
    private SatelliteImage satelliteImage;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "storm_id", nullable = false)
    private Storm storm;

    @Column(name = "status", length = 32, nullable = false)
    private String status = "PENDING";

    @Column(name = "predicted_t_number", length = 16)
    private String predictedTNumber;

    @Column(name = "confidence_score")
    private Double confidenceScore;

    @Column(name = "estimated_wind_kts")
    private Double estimatedWindKts;

    /** With the storm's earlier passes. The T-number and the strength group follow from it. */
    @Column(name = "storm_wind_kts")
    private Double stormWindKts;

    @Column(name = "strength_group", length = 32)
    private String strengthGroup;

    @Column(name = "group_confidence")
    private Double groupConfidence;

    @Column(name = "model_name", length = 64)
    private String modelName;

    @Column(name = "model_version", length = 32)
    private String modelVersion;

    @Column(name = "error_message", columnDefinition = "TEXT")
    private String errorMessage;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "requested_by")
    private UserAccount requestedBy;

    @Column(name = "created_at_utc", nullable = false, updatable = false)
    private Instant createdAtUtc;

    @Column(name = "completed_at_utc")
    private Instant completedAtUtc;

    @PrePersist
    void onCreate() {
        if (this.createdAtUtc == null) this.createdAtUtc = Instant.now();
    }

    public Integer getId() { return id; }
    public SatelliteImage getSatelliteImage() { return satelliteImage; }
    public void setSatelliteImage(SatelliteImage satelliteImage) { this.satelliteImage = satelliteImage; }
    public Storm getStorm() { return storm; }
    public void setStorm(Storm storm) { this.storm = storm; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getPredictedTNumber() { return predictedTNumber; }
    public void setPredictedTNumber(String predictedTNumber) { this.predictedTNumber = predictedTNumber; }
    public Double getConfidenceScore() { return confidenceScore; }
    public void setConfidenceScore(Double confidenceScore) { this.confidenceScore = confidenceScore; }
    public Double getEstimatedWindKts() { return estimatedWindKts; }
    public void setEstimatedWindKts(Double estimatedWindKts) { this.estimatedWindKts = estimatedWindKts; }
    public Double getStormWindKts() { return stormWindKts; }
    public void setStormWindKts(Double stormWindKts) { this.stormWindKts = stormWindKts; }
    public String getStrengthGroup() { return strengthGroup; }
    public void setStrengthGroup(String strengthGroup) { this.strengthGroup = strengthGroup; }
    public Double getGroupConfidence() { return groupConfidence; }
    public void setGroupConfidence(Double groupConfidence) { this.groupConfidence = groupConfidence; }
    public String getModelName() { return modelName; }
    public void setModelName(String modelName) { this.modelName = modelName; }
    public String getModelVersion() { return modelVersion; }
    public void setModelVersion(String modelVersion) { this.modelVersion = modelVersion; }
    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
    public UserAccount getRequestedBy() { return requestedBy; }
    public void setRequestedBy(UserAccount requestedBy) { this.requestedBy = requestedBy; }
    public Instant getCreatedAtUtc() { return createdAtUtc; }
    public Instant getCompletedAtUtc() { return completedAtUtc; }
    public void setCompletedAtUtc(Instant completedAtUtc) { this.completedAtUtc = completedAtUtc; }
}
