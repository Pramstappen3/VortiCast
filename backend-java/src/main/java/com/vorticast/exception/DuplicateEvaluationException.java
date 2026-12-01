package com.vorticast.exception;

import java.util.Map;

public class DuplicateEvaluationException extends VortiCastException {
    public DuplicateEvaluationException(String evaluationId) {
        super(
            "Evaluation report with evaluation_id '" + evaluationId + "' already exists.",
            "DUPLICATE_EVALUATION",
            Map.of("evaluation_id", evaluationId)
        );
    }
}

