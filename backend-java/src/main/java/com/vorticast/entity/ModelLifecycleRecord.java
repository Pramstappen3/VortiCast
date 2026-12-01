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
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import java.util.List;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(
    name = "model_lifecycle_records",
    uniqueConstraints = {
        @UniqueConstraint(name = "uq_mlr_model_name_version", columnNames = {"model_name", "model_version"})
    },
    indexes = {
        @Index(name = "ix_mlr_state", columnList = "lifecycle_state")
    }
)
public class ModelLifecycleRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(name = "model_name", length = 64, nullable = false)
    private String modelName;

    @Column(name = "model_version", length = 32, nullable = false)
    private String modelVersion;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "training_run_id", foreignKey = @ForeignKey(name = "fk_mlr_training_run"))
    private ModelTrainingRun trainingRun;

    @Column(name = "evaluation_id", length = 64)
    private String evaluationId;

    @Column(name = "lifecycle_state", length = 32, nullable = false)
    private String lifecycleState = "TRAINED";

    @Column(name = "track_artifact_path", length = 512, nullable = false)
    private String trackArtifactPath;

    @Column(name = "track_artifact_sha256", length = 128, nullable = false)
    private String trackArtifactSha256;

    @Column(name = "intensity_artifact_path", length = 512, nullable = false)
    private String intensityArtifactPath;

    @Column(name = "intensity_artifact_sha256", length = 128, nullable = false)
    private String intensityArtifactSha256;

    @Column(name = "checksum_verified", nullable = false)
    private Boolean checksumVerified = Boolean.FALSE;

    @Column(name = "promotion_eligible", nullable = false)
    private Boolean promotionEligible = Boolean.FALSE;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "eligibility_reasons", columnDefinition = "jsonb", nullable = false)
    private List<String> eligibilityReasons = List.of();

    @Column(name = "reviewer_notes", columnDefinition = "TEXT")
    private String reviewerNotes;

    @Column(name = "approved_by", length = 128)
    private String approvedBy;

    @Column(name = "approved_at_utc")
    private Instant approvedAtUtc;

    @Column(name = "created_at_utc", nullable = false, updatable = false)
    private Instant createdAtUtc;

    @Column(name = "updated_at_utc", nullable = false)
    private Instant updatedAtUtc;

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        if (createdAtUtc == null) createdAtUtc = now;
        if (updatedAtUtc == null) updatedAtUtc = now;
        if (lifecycleState == null) lifecycleState = "TRAINED";
        if (checksumVerified == null) checksumVerified = Boolean.FALSE;
        if (promotionEligible == null) promotionEligible = Boolean.FALSE;
        if (eligibilityReasons == null) eligibilityReasons = List.of();
    }

    @PreUpdate
    void onUpdate() {
        updatedAtUtc = Instant.now();
    }

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }
    public String getModelName() { return modelName; }
    public void setModelName(String modelName) { this.modelName = modelName; }
    public String getModelVersion() { return modelVersion; }
    public void setModelVersion(String modelVersion) { this.modelVersion = modelVersion; }
    public ModelTrainingRun getTrainingRun() { return trainingRun; }
    public void setTrainingRun(ModelTrainingRun trainingRun) { this.trainingRun = trainingRun; }
    public String getEvaluationId() { return evaluationId; }
    public void setEvaluationId(String evaluationId) { this.evaluationId = evaluationId; }
    public String getLifecycleState() { return lifecycleState; }
    public void setLifecycleState(String lifecycleState) { this.lifecycleState = lifecycleState; }
    public String getTrackArtifactPath() { return trackArtifactPath; }
    public void setTrackArtifactPath(String trackArtifactPath) { this.trackArtifactPath = trackArtifactPath; }
    public String getTrackArtifactSha256() { return trackArtifactSha256; }
    public void setTrackArtifactSha256(String trackArtifactSha256) { this.trackArtifactSha256 = trackArtifactSha256; }
    public String getIntensityArtifactPath() { return intensityArtifactPath; }
    public void setIntensityArtifactPath(String intensityArtifactPath) { this.intensityArtifactPath = intensityArtifactPath; }
    public String getIntensityArtifactSha256() { return intensityArtifactSha256; }
    public void setIntensityArtifactSha256(String intensityArtifactSha256) { this.intensityArtifactSha256 = intensityArtifactSha256; }
    public Boolean getChecksumVerified() { return checksumVerified; }
    public void setChecksumVerified(Boolean checksumVerified) { this.checksumVerified = checksumVerified; }
    public Boolean getPromotionEligible() { return promotionEligible; }
    public void setPromotionEligible(Boolean promotionEligible) { this.promotionEligible = promotionEligible; }
    public List<String> getEligibilityReasons() { return eligibilityReasons; }
    public void setEligibilityReasons(List<String> eligibilityReasons) { this.eligibilityReasons = eligibilityReasons; }
    public String getReviewerNotes() { return reviewerNotes; }
    public void setReviewerNotes(String reviewerNotes) { this.reviewerNotes = reviewerNotes; }
    public String getApprovedBy() { return approvedBy; }
    public void setApprovedBy(String approvedBy) { this.approvedBy = approvedBy; }
    public Instant getApprovedAtUtc() { return approvedAtUtc; }
    public void setApprovedAtUtc(Instant approvedAtUtc) { this.approvedAtUtc = approvedAtUtc; }
    public Instant getCreatedAtUtc() { return createdAtUtc; }
    public Instant getUpdatedAtUtc() { return updatedAtUtc; }
}
