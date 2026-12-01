package com.vorticast.dto.request;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.constraints.NotBlank;

public record ModelLifecycleTransitionRequest(
    @NotBlank @JsonAlias("targetState") String targetState,
    @JsonAlias("evaluationId") String evaluationId,
    @JsonAlias("reviewerNotes") String reviewerNotes,
    @JsonAlias("approvedBy") String approvedBy,
    @JsonAlias("deploymentReference") String deploymentReference
) {}
