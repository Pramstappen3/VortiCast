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
import java.util.Map;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(
    name = "storm_environmental_features",
    uniqueConstraints = {
        @UniqueConstraint(
            name = "uq_storm_env_feat_obs_mode_synth",
            columnNames = {"storm_observation_id", "feature_version", "historical_as_of_mode", "is_synthetic"}
        )
    },
    indexes = {
        @Index(name = "ix_sef_storm_id", columnList = "storm_id"),
        @Index(name = "ix_sef_storm_mode_synth", columnList = "storm_id, historical_as_of_mode, is_synthetic"),
        @Index(name = "ix_sef_completeness", columnList = "storm_id, feature_completeness")
    }
)
public class StormEnvironmentalFeature {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "storm_id", nullable = false, foreignKey = @ForeignKey(name = "fk_sef_storm"))
    private Storm storm;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "storm_observation_id", nullable = false, foreignKey = @ForeignKey(name = "fk_sef_storm_obs"))
    private Observation stormObservation;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "feature_run_id", foreignKey = @ForeignKey(name = "fk_sef_feature_run"))
    private StormEnvironmentalFeatureRun featureRun;

    @Column(name = "feature_version", length = 32, nullable = false)
    private String featureVersion = "1.0.0";

    @Column(name = "historical_as_of_mode", nullable = false)
    private Boolean historicalAsOfMode = Boolean.TRUE;

    @Column(name = "is_synthetic", nullable = false)
    private Boolean isSynthetic = Boolean.FALSE;

    @Column(name = "sst_c")
    private Double sstC;

    @Column(name = "sst_available", nullable = false)
    private Boolean sstAvailable = Boolean.FALSE;

    @Column(name = "sst_quality", length = 32, nullable = false)
    private String sstQuality = "UNAVAILABLE";

    @Column(name = "sst_spatial_method", length = 32, nullable = false)
    private String sstSpatialMethod = "NONE";

    @Column(name = "sst_temporal_method", length = 32, nullable = false)
    private String sstTemporalMethod = "NONE";

    @Column(name = "sst_distance_km")
    private Double sstDistanceKm;

    @Column(name = "sst_time_offset_hours")
    private Double sstTimeOffsetHours;

    @Column(name = "sst_env_valid_time_utc")
    private Instant sstEnvValidTimeUtc;

    @Column(name = "sst_link_id")
    private Integer sstLinkId;

    @Column(name = "sst_dataset_id")
    private Integer sstDatasetId;

    @Column(name = "sst_source_name", length = 64)
    private String sstSourceName;

    @Column(name = "sst_source_version", length = 64)
    private String sstSourceVersion;

    @Column(name = "tchp_kj_cm2")
    private Double tchpKjCm2;

    @Column(name = "tchp_available", nullable = false)
    private Boolean tchpAvailable = Boolean.FALSE;

    @Column(name = "tchp_quality", length = 32, nullable = false)
    private String tchpQuality = "UNAVAILABLE";

    @Column(name = "tchp_spatial_method", length = 32, nullable = false)
    private String tchpSpatialMethod = "NONE";

    @Column(name = "tchp_temporal_method", length = 32, nullable = false)
    private String tchpTemporalMethod = "NONE";

    @Column(name = "tchp_distance_km")
    private Double tchpDistanceKm;

    @Column(name = "tchp_time_offset_hours")
    private Double tchpTimeOffsetHours;

    @Column(name = "tchp_env_valid_time_utc")
    private Instant tchpEnvValidTimeUtc;

    @Column(name = "tchp_link_id")
    private Integer tchpLinkId;

    @Column(name = "tchp_dataset_id")
    private Integer tchpDatasetId;

    @Column(name = "tchp_source_name", length = 64)
    private String tchpSourceName;

    @Column(name = "tchp_source_version", length = 64)
    private String tchpSourceVersion;

    @Column(name = "feature_completeness", length = 32, nullable = false)
    private String featureCompleteness = "UNAVAILABLE";

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "provenance", columnDefinition = "jsonb", nullable = false)
    private Map<String, Object> provenance = Map.of();

    @Column(name = "generated_at_utc", nullable = false)
    private Instant generatedAtUtc;

    @Column(name = "created_at_utc", nullable = false, updatable = false)
    private Instant createdAtUtc;

    @Column(name = "updated_at_utc", nullable = false)
    private Instant updatedAtUtc;

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        if (generatedAtUtc == null) generatedAtUtc = now;
        if (createdAtUtc == null) createdAtUtc = now;
        if (updatedAtUtc == null) updatedAtUtc = now;
        if (featureVersion == null) featureVersion = "1.0.0";
        if (historicalAsOfMode == null) historicalAsOfMode = Boolean.TRUE;
        if (isSynthetic == null) isSynthetic = Boolean.FALSE;
        if (sstAvailable == null) sstAvailable = Boolean.FALSE;
        if (tchpAvailable == null) tchpAvailable = Boolean.FALSE;
        if (provenance == null) provenance = Map.of();
    }

    @PreUpdate
    void onUpdate() {
        updatedAtUtc = Instant.now();
    }

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }

    public Storm getStorm() { return storm; }
    public void setStorm(Storm storm) { this.storm = storm; }

    public Observation getStormObservation() { return stormObservation; }
    public void setStormObservation(Observation stormObservation) { this.stormObservation = stormObservation; }

    public StormEnvironmentalFeatureRun getFeatureRun() { return featureRun; }
    public void setFeatureRun(StormEnvironmentalFeatureRun featureRun) { this.featureRun = featureRun; }

    public String getFeatureVersion() { return featureVersion; }
    public void setFeatureVersion(String featureVersion) { this.featureVersion = featureVersion; }

    public Boolean getHistoricalAsOfMode() { return historicalAsOfMode; }
    public void setHistoricalAsOfMode(Boolean historicalAsOfMode) { this.historicalAsOfMode = historicalAsOfMode; }

    public Boolean getIsSynthetic() { return isSynthetic; }
    public void setIsSynthetic(Boolean isSynthetic) { this.isSynthetic = isSynthetic; }

    public Double getSstC() { return sstC; }
    public void setSstC(Double sstC) { this.sstC = sstC; }

    public Boolean getSstAvailable() { return sstAvailable; }
    public void setSstAvailable(Boolean sstAvailable) { this.sstAvailable = sstAvailable; }

    public String getSstQuality() { return sstQuality; }
    public void setSstQuality(String sstQuality) { this.sstQuality = sstQuality; }

    public String getSstSpatialMethod() { return sstSpatialMethod; }
    public void setSstSpatialMethod(String sstSpatialMethod) { this.sstSpatialMethod = sstSpatialMethod; }

    public String getSstTemporalMethod() { return sstTemporalMethod; }
    public void setSstTemporalMethod(String sstTemporalMethod) { this.sstTemporalMethod = sstTemporalMethod; }

    public Double getSstDistanceKm() { return sstDistanceKm; }
    public void setSstDistanceKm(Double sstDistanceKm) { this.sstDistanceKm = sstDistanceKm; }

    public Double getSstTimeOffsetHours() { return sstTimeOffsetHours; }
    public void setSstTimeOffsetHours(Double sstTimeOffsetHours) { this.sstTimeOffsetHours = sstTimeOffsetHours; }

    public Instant getSstEnvValidTimeUtc() { return sstEnvValidTimeUtc; }
    public void setSstEnvValidTimeUtc(Instant sstEnvValidTimeUtc) { this.sstEnvValidTimeUtc = sstEnvValidTimeUtc; }

    public Integer getSstLinkId() { return sstLinkId; }
    public void setSstLinkId(Integer sstLinkId) { this.sstLinkId = sstLinkId; }

    public Integer getSstDatasetId() { return sstDatasetId; }
    public void setSstDatasetId(Integer sstDatasetId) { this.sstDatasetId = sstDatasetId; }

    public String getSstSourceName() { return sstSourceName; }
    public void setSstSourceName(String sstSourceName) { this.sstSourceName = sstSourceName; }

    public String getSstSourceVersion() { return sstSourceVersion; }
    public void setSstSourceVersion(String sstSourceVersion) { this.sstSourceVersion = sstSourceVersion; }

    public Double getTchpKjCm2() { return tchpKjCm2; }
    public void setTchpKjCm2(Double tchpKjCm2) { this.tchpKjCm2 = tchpKjCm2; }

    public Boolean getTchpAvailable() { return tchpAvailable; }
    public void setTchpAvailable(Boolean tchpAvailable) { this.tchpAvailable = tchpAvailable; }

    public String getTchpQuality() { return tchpQuality; }
    public void setTchpQuality(String tchpQuality) { this.tchpQuality = tchpQuality; }

    public String getTchpSpatialMethod() { return tchpSpatialMethod; }
    public void setTchpSpatialMethod(String tchpSpatialMethod) { this.tchpSpatialMethod = tchpSpatialMethod; }

    public String getTchpTemporalMethod() { return tchpTemporalMethod; }
    public void setTchpTemporalMethod(String tchpTemporalMethod) { this.tchpTemporalMethod = tchpTemporalMethod; }

    public Double getTchpDistanceKm() { return tchpDistanceKm; }
    public void setTchpDistanceKm(Double tchpDistanceKm) { this.tchpDistanceKm = tchpDistanceKm; }

    public Double getTchpTimeOffsetHours() { return tchpTimeOffsetHours; }
    public void setTchpTimeOffsetHours(Double tchpTimeOffsetHours) { this.tchpTimeOffsetHours = tchpTimeOffsetHours; }

    public Instant getTchpEnvValidTimeUtc() { return tchpEnvValidTimeUtc; }
    public void setTchpEnvValidTimeUtc(Instant tchpEnvValidTimeUtc) { this.tchpEnvValidTimeUtc = tchpEnvValidTimeUtc; }

    public Integer getTchpLinkId() { return tchpLinkId; }
    public void setTchpLinkId(Integer tchpLinkId) { this.tchpLinkId = tchpLinkId; }

    public Integer getTchpDatasetId() { return tchpDatasetId; }
    public void setTchpDatasetId(Integer tchpDatasetId) { this.tchpDatasetId = tchpDatasetId; }

    public String getTchpSourceName() { return tchpSourceName; }
    public void setTchpSourceName(String tchpSourceName) { this.tchpSourceName = tchpSourceName; }

    public String getTchpSourceVersion() { return tchpSourceVersion; }
    public void setTchpSourceVersion(String tchpSourceVersion) { this.tchpSourceVersion = tchpSourceVersion; }

    public String getFeatureCompleteness() { return featureCompleteness; }
    public void setFeatureCompleteness(String featureCompleteness) { this.featureCompleteness = featureCompleteness; }

    public Map<String, Object> getProvenance() { return provenance; }
    public void setProvenance(Map<String, Object> provenance) { this.provenance = provenance; }

    public Instant getGeneratedAtUtc() { return generatedAtUtc; }
    public void setGeneratedAtUtc(Instant generatedAtUtc) { this.generatedAtUtc = generatedAtUtc; }

    public Instant getCreatedAtUtc() { return createdAtUtc; }
    public void setCreatedAtUtc(Instant createdAtUtc) { this.createdAtUtc = createdAtUtc; }

    public Instant getUpdatedAtUtc() { return updatedAtUtc; }
    public void setUpdatedAtUtc(Instant updatedAtUtc) { this.updatedAtUtc = updatedAtUtc; }
}
