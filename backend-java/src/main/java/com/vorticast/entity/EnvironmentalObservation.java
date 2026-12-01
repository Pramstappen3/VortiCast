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
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;

@Entity
@Table(
    name = "environmental_observations",
    uniqueConstraints = {
        @UniqueConstraint(name = "uq_env_obs_dataset_point", columnNames = {"dataset_id", "valid_time_utc", "latitude", "longitude"})
    },
    indexes = {
        @Index(name = "ix_env_obs_dataset_time", columnList = "dataset_id, valid_time_utc"),
        @Index(name = "ix_env_obs_storm_id", columnList = "storm_id")
    }
)
public class EnvironmentalObservation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "dataset_id", nullable = false, foreignKey = @ForeignKey(name = "fk_env_obs_dataset"))
    private EnvironmentalDataset dataset;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "storm_id", foreignKey = @ForeignKey(name = "fk_env_obs_storm"))
    private Storm storm;

    @Column(name = "valid_time_utc", nullable = false)
    private Instant validTimeUtc;

    @Column(name = "latitude", nullable = false)
    private Double latitude;

    @Column(name = "longitude", nullable = false)
    private Double longitude;

    @Column(name = "measurement_value", nullable = false)
    private Double value;

    @Column(name = "units", length = 32, nullable = false)
    private String units;

    @Column(name = "quality_flag", length = 32)
    private String qualityFlag;

    @Column(name = "created_at_utc", nullable = false, updatable = false)
    private Instant createdAtUtc;

    @PrePersist
    void onCreate() {
        if (createdAtUtc == null) createdAtUtc = Instant.now();
    }

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }

    public EnvironmentalDataset getDataset() { return dataset; }
    public void setDataset(EnvironmentalDataset dataset) { this.dataset = dataset; }

    public Storm getStorm() { return storm; }
    public void setStorm(Storm storm) { this.storm = storm; }

    public Instant getValidTimeUtc() { return validTimeUtc; }
    public void setValidTimeUtc(Instant validTimeUtc) { this.validTimeUtc = validTimeUtc; }

    public Double getLatitude() { return latitude; }
    public void setLatitude(Double latitude) { this.latitude = latitude; }

    public Double getLongitude() { return longitude; }
    public void setLongitude(Double longitude) { this.longitude = longitude; }

    public Double getValue() { return value; }
    public void setValue(Double value) { this.value = value; }

    public String getUnits() { return units; }
    public void setUnits(String units) { this.units = units; }

    public String getQualityFlag() { return qualityFlag; }
    public void setQualityFlag(String qualityFlag) { this.qualityFlag = qualityFlag; }

    public Instant getCreatedAtUtc() { return createdAtUtc; }
}
