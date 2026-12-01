package com.vorticast.dto.response;

import com.vorticast.entity.ModelEvaluation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.List;
import java.util.Map;

public record ModelEvaluationReportDto(
    @NotBlank String evaluationId,
    @NotNull Instant evaluatedAtUtc,
    @NotBlank String modelName,
    @NotBlank String modelVersion,
    @NotBlank String datasetName,
    String datasetVersion,
    @NotBlank String datasetSplit,
    @NotBlank String evaluationMethod,
    @Min(1) Integer forecastHorizonHours,
    @NotNull @Min(0) Integer trackSampleCount,
    @NotNull @Min(0) Integer intensitySampleCount,
    @NotNull @Valid TrackMetricsDto trackMetrics,
    @NotNull @Valid IntensityMetricsDto intensityMetrics,
    @NotNull List<String> limitations,
    Map<String, Object> additionalMetadata
) {
    public record TrackMetricsDto(
        Double meanErrorKm,
        Double medianErrorKm,
        Double maxErrorKm,
        Double latitudeMaeDeg,
        Double longitudeMaeDeg
    ) {}

    public record IntensityMetricsDto(
        Double windMaeKts,
        Double windRmseKts
    ) {}

    public static ModelEvaluationReportDto from(ModelEvaluation e) {
        return new ModelEvaluationReportDto(
            e.getEvaluationId(),
            e.getEvaluatedAtUtc(),
            e.getModelName(),
            e.getModelVersion(),
            e.getDatasetName(),
            e.getDatasetVersion(),
            e.getDatasetSplit(),
            e.getEvaluationMethod(),
            e.getForecastHorizonHours(),
            e.getTrackSampleCount(),
            e.getIntensitySampleCount(),
            new TrackMetricsDto(
                e.getTrackMeanErrorKm(),
                e.getTrackMedianErrorKm(),
                e.getTrackMaxErrorKm(),
                e.getLatitudeMaeDeg(),
                e.getLongitudeMaeDeg()
            ),
            new IntensityMetricsDto(
                e.getWindMaeKts(),
                e.getWindRmseKts()
            ),
            e.getLimitations(),
            e.getAdditionalMetadata()
        );
    }
}

