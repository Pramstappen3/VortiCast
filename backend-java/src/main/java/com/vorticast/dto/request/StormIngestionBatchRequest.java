package com.vorticast.dto.request;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.Map;

public record StormIngestionBatchRequest(
    @JsonProperty("source_name") @JsonAlias("sourceName")
    @NotBlank @Size(max = 64) String sourceName,

    @JsonProperty("dataset_version") @JsonAlias("datasetVersion")
    @Size(max = 64) String datasetVersion,

    @JsonProperty("dataset_checksum_sha256") @JsonAlias("datasetChecksumSha256")
    @Size(max = 128) String datasetChecksumSha256,

    @JsonProperty("metadata")
    Map<String, Object> metadata,

    @JsonProperty("storms")
    @NotEmpty @Valid List<StormPayload> storms
) {
    public record StormPayload(
        @JsonProperty("external_id") @JsonAlias("externalId")
        @NotBlank @Size(max = 64) String externalId,

        @JsonProperty("name")
        @Size(max = 64) String name,

        @JsonProperty("basin")
        @NotBlank @Size(max = 16) String basin,

        @JsonProperty("data_source") @JsonAlias("dataSource")
        @Size(max = 32) String dataSource,

        @JsonProperty("observations")
        @NotEmpty @Valid List<ObservationPayload> observations
    ) {}

    public record ObservationPayload(
        @JsonProperty("timestamp_utc") @JsonAlias("timestampUtc")
        @NotNull Instant timestampUtc,

        @JsonProperty("latitude")
        @NotNull @DecimalMin("-90.0") @DecimalMax("90.0") Double latitude,

        @JsonProperty("longitude")
        @NotNull @DecimalMin("-180.0") @DecimalMax("180.0") Double longitude,

        @JsonProperty("wind_speed_kts") @JsonAlias("windSpeedKts")
        Double windSpeedKts,

        @JsonProperty("central_pressure_mb") @JsonAlias("centralPressureMb")
        Double centralPressureMb,

        @JsonProperty("source_record_id") @JsonAlias("sourceRecordId")
        @Size(max = 64) String sourceRecordId,

        @JsonProperty("quality_indicator") @JsonAlias("qualityIndicator")
        @Size(max = 32) String qualityIndicator
    ) {}
}
