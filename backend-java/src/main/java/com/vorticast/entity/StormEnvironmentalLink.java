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
    name = "storm_environmental_links",
    uniqueConstraints = {
        @UniqueConstraint(name = "uq_storm_env_link_obs_dataset", columnNames = {"storm_observation_id", "dataset_id"})
    },
    indexes = {
        @Index(name = "ix_sel_storm_id", columnList = "storm_id"),
        @Index(name = "ix_sel_storm_type_quality", columnList = "storm_id, dataset_type, match_quality"),
        @Index(name = "ix_sel_env_obs_id", columnList = "environmental_observation_id"),
        @Index(name = "ix_sel_dataset_id", columnList = "dataset_id"),
        @Index(name = "ix_sel_storm_synth", columnList = "storm_id, is_synthetic")
    }
)
public class StormEnvironmentalLink {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "storm_id", nullable = false, foreignKey = @ForeignKey(name = "fk_sel_storm"))
    private Storm storm;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "storm_observation_id", nullable = false, foreignKey = @ForeignKey(name = "fk_sel_storm_obs"))
    private Observation stormObservation;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "dataset_id", nullable = false, foreignKey = @ForeignKey(name = "fk_sel_dataset"))
    private EnvironmentalDataset dataset;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "environmental_observation_id", foreignKey = @ForeignKey(name = "fk_sel_env_obs"))
    private EnvironmentalObservation environmentalObservation;

    @Column(name = "dataset_type", length = 32, nullable = false)
    private String datasetType;

    @Column(name = "variable_name", length = 64, nullable = false)
    private String variableName;

    @Column(name = "matched_value")
    private Double matchedValue;

    @Column(name = "units", length = 32)
    private String units;

    @Column(name = "spatial_method", length = 32, nullable = false)
    private String spatialMethod;

    @Column(name = "temporal_method", length = 32, nullable = false)
    private String temporalMethod;

    @Column(name = "match_quality", length = 32, nullable = false)
    private String matchQuality;

    @Column(name = "spatial_distance_km")
    private Double spatialDistanceKm;

    @Column(name = "temporal_offset_hours")
    private Double temporalOffsetHours;

    @Column(name = "temporal_offset_seconds")
    private Long temporalOffsetSeconds;

    @Column(name = "env_valid_time_utc")
    private Instant envValidTimeUtc;

    @Column(name = "env_latitude")
    private Double envLatitude;

    @Column(name = "env_longitude")
    private Double envLongitude;

    @Column(name = "is_synthetic", nullable = false)
    private Boolean isSynthetic = Boolean.FALSE;

    @Column(name = "historical_as_of_mode", nullable = false)
    private Boolean historicalAsOfMode = Boolean.FALSE;

    @Column(name = "mapping_algorithm_version", length = 32, nullable = false)
    private String mappingAlgorithmVersion = "1.0.0";

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "provenance", columnDefinition = "jsonb", nullable = false)
    private Map<String, Object> provenance = Map.of();

    @Column(name = "calculated_at_utc", nullable = false)
    private Instant calculatedAtUtc;

    @Column(name = "created_at_utc", nullable = false, updatable = false)
    private Instant createdAtUtc;

    @Column(name = "updated_at_utc", nullable = false)
    private Instant updatedAtUtc;

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        if (calculatedAtUtc == null) calculatedAtUtc = now;
        if (createdAtUtc == null) createdAtUtc = now;
        if (updatedAtUtc == null) updatedAtUtc = now;
        if (isSynthetic == null) isSynthetic = Boolean.FALSE;
        if (historicalAsOfMode == null) historicalAsOfMode = Boolean.FALSE;
        if (mappingAlgorithmVersion == null) mappingAlgorithmVersion = "1.0.0";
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

    public EnvironmentalDataset getDataset() { return dataset; }
    public void setDataset(EnvironmentalDataset dataset) { this.dataset = dataset; }

    public EnvironmentalObservation getEnvironmentalObservation() { return environmentalObservation; }
    public void setEnvironmentalObservation(EnvironmentalObservation environmentalObservation) {
        this.environmentalObservation = environmentalObservation;
    }

    public String getDatasetType() { return datasetType; }
    public void setDatasetType(String datasetType) { this.datasetType = datasetType; }

    public String getVariableName() { return variableName; }
    public void setVariableName(String variableName) { this.variableName = variableName; }

    public Double getMatchedValue() { return matchedValue; }
    public void setMatchedValue(Double matchedValue) { this.matchedValue = matchedValue; }

    public String getUnits() { return units; }
    public void setUnits(String units) { this.units = units; }

    public String getSpatialMethod() { return spatialMethod; }
    public void setSpatialMethod(String spatialMethod) { this.spatialMethod = spatialMethod; }

    public String getTemporalMethod() { return temporalMethod; }
    public void setTemporalMethod(String temporalMethod) { this.temporalMethod = temporalMethod; }

    public String getMatchQuality() { return matchQuality; }
    public void setMatchQuality(String matchQuality) { this.matchQuality = matchQuality; }

    public Double getSpatialDistanceKm() { return spatialDistanceKm; }
    public void setSpatialDistanceKm(Double spatialDistanceKm) { this.spatialDistanceKm = spatialDistanceKm; }

    public Double getTemporalOffsetHours() { return temporalOffsetHours; }
    public void setTemporalOffsetHours(Double temporalOffsetHours) { this.temporalOffsetHours = temporalOffsetHours; }

    public Long getTemporalOffsetSeconds() { return temporalOffsetSeconds; }
    public void setTemporalOffsetSeconds(Long temporalOffsetSeconds) { this.temporalOffsetSeconds = temporalOffsetSeconds; }

    public Instant getEnvValidTimeUtc() { return envValidTimeUtc; }
    public void setEnvValidTimeUtc(Instant envValidTimeUtc) { this.envValidTimeUtc = envValidTimeUtc; }

    public Double getEnvLatitude() { return envLatitude; }
    public void setEnvLatitude(Double envLatitude) { this.envLatitude = envLatitude; }

    public Double getEnvLongitude() { return envLongitude; }
    public void setEnvLongitude(Double envLongitude) { this.envLongitude = envLongitude; }

    public Boolean getIsSynthetic() { return isSynthetic; }
    public void setIsSynthetic(Boolean isSynthetic) { this.isSynthetic = isSynthetic; }

    public Boolean getHistoricalAsOfMode() { return historicalAsOfMode; }
    public void setHistoricalAsOfMode(Boolean historicalAsOfMode) { this.historicalAsOfMode = historicalAsOfMode; }

    public String getMappingAlgorithmVersion() { return mappingAlgorithmVersion; }
    public void setMappingAlgorithmVersion(String mappingAlgorithmVersion) {
        this.mappingAlgorithmVersion = mappingAlgorithmVersion;
    }

    public Map<String, Object> getProvenance() { return provenance; }
    public void setProvenance(Map<String, Object> provenance) { this.provenance = provenance; }

    public Instant getCalculatedAtUtc() { return calculatedAtUtc; }
    public void setCalculatedAtUtc(Instant calculatedAtUtc) { this.calculatedAtUtc = calculatedAtUtc; }

    public Instant getCreatedAtUtc() { return createdAtUtc; }
    public Instant getUpdatedAtUtc() { return updatedAtUtc; }
}
