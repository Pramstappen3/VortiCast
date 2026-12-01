package com.vorticast.dto.response;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.vorticast.entity.ModelTrainingRun;
import jakarta.validation.constraints.NotBlank;
import java.time.Instant;
import java.util.Map;

public record ModelTrainingRunDto(
    Integer id,
    @NotBlank @JsonAlias("runId") String runId,
    @NotBlank @JsonAlias("modelFamily") String modelFamily,
    @NotBlank @JsonAlias("modelVersion") String modelVersion,
    @NotBlank String status,
    @NotBlank @JsonAlias("datasetName") String datasetName,
    @JsonAlias("datasetVersion") String datasetVersion,
    @NotBlank @JsonAlias("datasetSha256") String datasetSha256,
    @JsonAlias("datasetRowCount") Integer datasetRowCount,
    @JsonAlias("stormCount") Integer stormCount,
    @JsonAlias("trainStormCount") Integer trainStormCount,
    @JsonAlias("valStormCount") Integer valStormCount,
    @JsonAlias("testStormCount") Integer testStormCount,
    @JsonAlias("forecastHorizonHours") Integer forecastHorizonHours,
    @JsonAlias("randomSeed") Integer randomSeed,
    @JsonAlias("pythonVersion") String pythonVersion,
    @JsonAlias("gitCommit") String gitCommit,
    @JsonAlias("durationSeconds") Double durationSeconds,
    Map<String, Object> hyperparameters,
    @JsonAlias("validationMetrics") Map<String, Object> validationMetrics,
    @JsonAlias("testMetrics") Map<String, Object> testMetrics,
    @JsonAlias("splitManifest") Map<String, Object> splitManifest,
    @JsonAlias("artifactManifest") Map<String, Object> artifactManifest,
    @JsonAlias("trainingManifest") Map<String, Object> trainingManifest,
    @JsonAlias("errorSummary") String errorSummary,
    @JsonAlias("startedAtUtc") Instant startedAtUtc,
    @JsonAlias("completedAtUtc") Instant completedAtUtc
) {
    public static ModelTrainingRunDto from(ModelTrainingRun r) {
        return new ModelTrainingRunDto(
            r.getId(),
            r.getRunId(),
            r.getModelFamily(),
            r.getModelVersion(),
            r.getStatus(),
            r.getDatasetName(),
            r.getDatasetVersion(),
            r.getDatasetSha256(),
            r.getDatasetRowCount(),
            r.getStormCount(),
            r.getTrainStormCount(),
            r.getValStormCount(),
            r.getTestStormCount(),
            r.getForecastHorizonHours(),
            r.getRandomSeed(),
            r.getPythonVersion(),
            r.getGitCommit(),
            r.getDurationSeconds(),
            r.getHyperparameters(),
            r.getValidationMetrics(),
            r.getTestMetrics(),
            r.getSplitManifest(),
            r.getArtifactManifest(),
            r.getTrainingManifest(),
            r.getErrorSummary(),
            r.getStartedAtUtc(),
            r.getCompletedAtUtc()
        );
    }
}
