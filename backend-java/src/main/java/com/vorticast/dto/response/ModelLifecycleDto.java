package com.vorticast.dto.response;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.vorticast.entity.ModelLifecycleRecord;
import java.time.Instant;
import java.util.List;

public record ModelLifecycleDto(
    Integer id,
    @JsonAlias("modelName") String modelName,
    @JsonAlias("modelVersion") String modelVersion,
    @JsonAlias("trainingRunIdStr") String trainingRunIdStr,
    @JsonAlias("evaluationId") String evaluationId,
    @JsonAlias("lifecycleState") String lifecycleState,
    @JsonAlias("trackArtifactSha256") String trackArtifactSha256,
    @JsonAlias("intensityArtifactSha256") String intensityArtifactSha256,
    @JsonAlias("checksumVerified") Boolean checksumVerified,
    @JsonAlias("promotionEligible") Boolean promotionEligible,
    @JsonAlias("eligibilityReasons") List<String> eligibilityReasons,
    @JsonAlias("reviewerNotes") String reviewerNotes,
    @JsonAlias("approvedBy") String approvedBy,
    @JsonAlias("approvedAtUtc") Instant approvedAtUtc,
    @JsonAlias("createdAtUtc") Instant createdAtUtc,
    @JsonAlias("updatedAtUtc") Instant updatedAtUtc
) {
    public static ModelLifecycleDto from(ModelLifecycleRecord rec) {
        return new ModelLifecycleDto(
            rec.getId(),
            rec.getModelName(),
            rec.getModelVersion(),
            rec.getTrainingRun() != null ? rec.getTrainingRun().getRunId() : null,
            rec.getEvaluationId(),
            rec.getLifecycleState(),
            rec.getTrackArtifactSha256(),
            rec.getIntensityArtifactSha256(),
            rec.getChecksumVerified(),
            rec.getPromotionEligible(),
            rec.getEligibilityReasons(),
            rec.getReviewerNotes(),
            rec.getApprovedBy(),
            rec.getApprovedAtUtc(),
            rec.getCreatedAtUtc(),
            rec.getUpdatedAtUtc()
        );
    }
}
