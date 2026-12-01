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
    name = "observations",
    uniqueConstraints = {
        @UniqueConstraint(name = "uq_storm_obs_source", columnNames = {"storm_id", "timestamp_utc", "data_source"})
    },
    indexes = {
        @Index(name = "idx_obs_storm_time", columnList = "storm_id, timestamp_utc"),
        @Index(name = "ix_observations_storm_id", columnList = "storm_id"),
        @Index(name = "ix_observations_timestamp_utc", columnList = "timestamp_utc")
    }
)
public class Observation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "storm_id", nullable = false, foreignKey = @ForeignKey(name = "fk_observations_storm"))
    private Storm storm;

    @Column(name = "timestamp_utc", nullable = false)
    private Instant timestampUtc;

    @Column(name = "latitude", nullable = false)
    private Double latitude;

    @Column(name = "longitude", nullable = false)
    private Double longitude;

    @Column(name = "wind_speed_kts")
    private Double windSpeedKts;

    @Column(name = "wind_speed_unit", length = 16, nullable = false)
    private String windSpeedUnit = "knots";

    @Column(name = "central_pressure_mb")
    private Double centralPressureMb;

    @Column(name = "pressure_unit", length = 16, nullable = false)
    private String pressureUnit = "mb";

    @Column(name = "data_source", length = 32, nullable = false)
    private String dataSource = "IBTrACS";

    @Column(name = "source_record_id", length = 64)
    private String sourceRecordId;

    @Column(name = "quality_indicator", length = 32)
    private String qualityIndicator;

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
    public Instant getTimestampUtc() { return timestampUtc; }
    public void setTimestampUtc(Instant timestampUtc) { this.timestampUtc = timestampUtc; }
    public Double getLatitude() { return latitude; }
    public void setLatitude(Double latitude) { this.latitude = latitude; }
    public Double getLongitude() { return longitude; }
    public void setLongitude(Double longitude) { this.longitude = longitude; }
    public Double getWindSpeedKts() { return windSpeedKts; }
    public void setWindSpeedKts(Double windSpeedKts) { this.windSpeedKts = windSpeedKts; }
    public String getWindSpeedUnit() { return windSpeedUnit; }
    public void setWindSpeedUnit(String windSpeedUnit) { this.windSpeedUnit = windSpeedUnit; }
    public Double getCentralPressureMb() { return centralPressureMb; }
    public void setCentralPressureMb(Double centralPressureMb) { this.centralPressureMb = centralPressureMb; }
    public String getPressureUnit() { return pressureUnit; }
    public void setPressureUnit(String pressureUnit) { this.pressureUnit = pressureUnit; }
    public String getDataSource() { return dataSource; }
    public void setDataSource(String dataSource) { this.dataSource = dataSource; }
    public String getSourceRecordId() { return sourceRecordId; }
    public void setSourceRecordId(String sourceRecordId) { this.sourceRecordId = sourceRecordId; }
    public String getQualityIndicator() { return qualityIndicator; }
    public void setQualityIndicator(String qualityIndicator) { this.qualityIndicator = qualityIndicator; }
    public Instant getCreatedAt() { return createdAt; }
}

