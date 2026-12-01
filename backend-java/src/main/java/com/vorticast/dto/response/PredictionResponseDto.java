package com.vorticast.dto.response;

import com.vorticast.entity.Prediction;
import java.time.Instant;
import java.util.Map;

public record PredictionResponseDto(
    Integer id,
    Integer stormId,
    Instant issuedAtUtc,
    Instant validAtUtc,
    Integer forecastHorizonHours,
    Double predictedLatitude,
    Double predictedLongitude,
    Double predictedWindSpeedKts,
    String windSpeedUnit,
    String modelName,
    String modelVersion,
    String intensityModelName,
    String intensityModelVersion,
    String inputSnapshotId,
    Map<String, Object> evaluationMetadata,
    String status,
    Instant createdAt,
    PredictionIntelligenceDto intelligence
) {
    public static PredictionResponseDto from(Prediction p) {
        return from(p, null);
    }

    public static PredictionResponseDto from(Prediction p, PredictionIntelligenceDto intelligence) {
        return new PredictionResponseDto(
            p.getId(),
            p.getStorm().getId(),
            p.getIssuedAtUtc(),
            p.getValidAtUtc(),
            p.getForecastHorizonHours(),
            p.getPredictedLatitude(),
            p.getPredictedLongitude(),
            p.getPredictedWindSpeedKts(),
            p.getWindSpeedUnit(),
            p.getModelName(),
            p.getModelVersion(),
            p.getIntensityModelName(),
            p.getIntensityModelVersion(),
            p.getInputSnapshotId(),
            p.getEvaluationMetadata(),
            p.getStatus(),
            p.getCreatedAt(),
            intelligence
        );
    }
}
