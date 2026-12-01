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
import java.time.Instant;

@Entity
@Table(
    name = "environmental_datasets",
    indexes = {
        @Index(name = "ix_env_datasets_type", columnList = "dataset_type"),
        @Index(name = "ix_env_datasets_category", columnList = "data_category")
    }
)
public class EnvironmentalDataset {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(name = "dataset_key", length = 128, nullable = false, unique = true)
    private String datasetKey;

    @Column(name = "dataset_type", length = 32, nullable = false)
    private String datasetType;

    @Column(name = "data_category", length = 32, nullable = false)
    private String dataCategory = "OBSERVATIONAL";

    @Column(name = "source_name", length = 64, nullable = false)
    private String sourceName;

    @Column(name = "source_version", length = 64)
    private String sourceVersion;

    @Column(name = "variable_name", length = 64, nullable = false)
    private String variableName;

    @Column(name = "units", length = 32, nullable = false)
    private String units;

    @Column(name = "spatial_resolution", length = 64)
    private String spatialResolution;

    @Column(name = "temporal_resolution", length = 64)
    private String temporalResolution;

    @Column(name = "coverage_start_utc")
    private Instant coverageStartUtc;

    @Column(name = "coverage_end_utc")
    private Instant coverageEndUtc;

    @Column(name = "geographic_coverage", length = 128)
    private String geographicCoverage;

    @Column(name = "storage_reference", length = 512)
    private String storageReference;

    @Column(name = "checksum_sha256", length = 128)
    private String checksumSha256;

    @Column(name = "provenance", columnDefinition = "TEXT")
    private String provenance;

    @Column(name = "is_synthetic", nullable = false)
    private Boolean isSynthetic = Boolean.FALSE;

    @Column(name = "created_at_utc", nullable = false, updatable = false)
    private Instant createdAtUtc;

    @Column(name = "updated_at_utc", nullable = false)
    private Instant updatedAtUtc;

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        createdAtUtc = now;
        updatedAtUtc = now;
        if (dataCategory == null) dataCategory = "OBSERVATIONAL";
        if (isSynthetic == null) isSynthetic = Boolean.FALSE;
    }

    @PreUpdate
    void onUpdate() {
        updatedAtUtc = Instant.now();
    }

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }

    public String getDatasetKey() { return datasetKey; }
    public void setDatasetKey(String datasetKey) { this.datasetKey = datasetKey; }

    public String getDatasetType() { return datasetType; }
    public void setDatasetType(String datasetType) { this.datasetType = datasetType; }

    public String getDataCategory() { return dataCategory; }
    public void setDataCategory(String dataCategory) { this.dataCategory = dataCategory; }

    public String getSourceName() { return sourceName; }
    public void setSourceName(String sourceName) { this.sourceName = sourceName; }

    public String getSourceVersion() { return sourceVersion; }
    public void setSourceVersion(String sourceVersion) { this.sourceVersion = sourceVersion; }

    public String getVariableName() { return variableName; }
    public void setVariableName(String variableName) { this.variableName = variableName; }

    public String getUnits() { return units; }
    public void setUnits(String units) { this.units = units; }

    public String getSpatialResolution() { return spatialResolution; }
    public void setSpatialResolution(String spatialResolution) { this.spatialResolution = spatialResolution; }

    public String getTemporalResolution() { return temporalResolution; }
    public void setTemporalResolution(String temporalResolution) { this.temporalResolution = temporalResolution; }

    public Instant getCoverageStartUtc() { return coverageStartUtc; }
    public void setCoverageStartUtc(Instant coverageStartUtc) { this.coverageStartUtc = coverageStartUtc; }

    public Instant getCoverageEndUtc() { return coverageEndUtc; }
    public void setCoverageEndUtc(Instant coverageEndUtc) { this.coverageEndUtc = coverageEndUtc; }

    public String getGeographicCoverage() { return geographicCoverage; }
    public void setGeographicCoverage(String geographicCoverage) { this.geographicCoverage = geographicCoverage; }

    public String getStorageReference() { return storageReference; }
    public void setStorageReference(String storageReference) { this.storageReference = storageReference; }

    public String getChecksumSha256() { return checksumSha256; }
    public void setChecksumSha256(String checksumSha256) { this.checksumSha256 = checksumSha256; }

    public String getProvenance() { return provenance; }
    public void setProvenance(String provenance) { this.provenance = provenance; }

    public Boolean getIsSynthetic() { return isSynthetic; }
    public void setIsSynthetic(Boolean isSynthetic) { this.isSynthetic = isSynthetic; }

    public Instant getCreatedAtUtc() { return createdAtUtc; }
    public Instant getUpdatedAtUtc() { return updatedAtUtc; }
}
