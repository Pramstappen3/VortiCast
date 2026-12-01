package com.vorticast.dto.request;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.Map;

public record EnvironmentalIngestionRequest(
    @JsonProperty("dataset_key") @JsonAlias("datasetKey")
    @NotBlank @Size(max = 128) String datasetKey,

    @JsonProperty("dataset_type") @JsonAlias("datasetType")
    @NotBlank @Size(max = 32) String datasetType,

    @JsonProperty("data_category") @JsonAlias("dataCategory")
    @NotBlank @Size(max = 32) String dataCategory,

    @JsonProperty("source_name") @JsonAlias("sourceName")
    @NotBlank @Size(max = 64) String sourceName,

    @JsonProperty("source_version") @JsonAlias("sourceVersion")
    @Size(max = 64) String sourceVersion,

    @JsonProperty("variable_name") @JsonAlias("variableName")
    @NotBlank @Size(max = 64) String variableName,

    @JsonProperty("units")
    @NotBlank @Size(max = 32) String units,

    @JsonProperty("spatial_resolution") @JsonAlias("spatialResolution")
    @Size(max = 64) String spatialResolution,

    @JsonProperty("temporal_resolution") @JsonAlias("temporalResolution")
    @Size(max = 64) String temporalResolution,

    @JsonProperty("coverage_start_utc") @JsonAlias("coverageStartUtc")
    Instant coverageStartUtc,

    @JsonProperty("coverage_end_utc") @JsonAlias("coverageEndUtc")
    Instant coverageEndUtc,

    @JsonProperty("geographic_coverage") @JsonAlias("geographicCoverage")
    @Size(max = 128) String geographicCoverage,

    @JsonProperty("storage_reference") @JsonAlias("storageReference")
    @Size(max = 512) String storageReference,

    @JsonProperty("checksum_sha256") @JsonAlias("checksumSha256")
    @Size(max = 128) String checksumSha256,

    @JsonProperty("provenance")
    String provenance,

    @JsonProperty("is_synthetic") @JsonAlias("isSynthetic")
    Boolean isSynthetic,

    @JsonProperty("metadata")
    Map<String, Object> metadata,

    @JsonProperty("observations")
    @Valid List<EnvironmentalObservationPayload> observations
) {
    public record EnvironmentalObservationPayload(
        @JsonProperty("storm_external_id") @JsonAlias("stormExternalId")
        @Size(max = 64) String stormExternalId,

        @JsonProperty("valid_time_utc") @JsonAlias("validTimeUtc")
        @NotNull Instant validTimeUtc,

        @JsonProperty("latitude")
        @NotNull @DecimalMin("-90.0") @DecimalMax("90.0") Double latitude,

        @JsonProperty("longitude")
        @NotNull @DecimalMin("-180.0") @DecimalMax("180.0") Double longitude,

        @JsonProperty("value")
        @NotNull Double value,

        @JsonProperty("units")
        @Size(max = 32) String units,

        @JsonProperty("quality_flag") @JsonAlias("qualityFlag")
        @Size(max = 32) String qualityFlag
    ) {}
}
