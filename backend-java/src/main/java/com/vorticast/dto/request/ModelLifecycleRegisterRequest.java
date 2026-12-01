package com.vorticast.dto.request;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.constraints.NotBlank;

public record ModelLifecycleRegisterRequest(
    @NotBlank @JsonAlias("modelName") String modelName,
    @NotBlank @JsonAlias("modelVersion") String modelVersion,
    @JsonAlias("trainingRunIdStr") String trainingRunIdStr,
    @JsonAlias("evaluationId") String evaluationId,
    @JsonAlias("lifecycleState") String lifecycleState,
    @NotBlank @JsonAlias("trackArtifactPath") String trackArtifactPath,
    @NotBlank @JsonAlias("trackArtifactSha256") String trackArtifactSha256,
    @NotBlank @JsonAlias("intensityArtifactPath") String intensityArtifactPath,
    @NotBlank @JsonAlias("intensityArtifactSha256") String intensityArtifactSha256,
    @JsonAlias("checksumVerified") Boolean checksumVerified,
    @JsonAlias("reviewerNotes") String reviewerNotes,
    @JsonAlias("approvedBy") String approvedBy
) {}
