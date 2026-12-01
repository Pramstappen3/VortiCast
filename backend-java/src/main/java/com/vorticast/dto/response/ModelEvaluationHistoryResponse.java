package com.vorticast.dto.response;

import java.util.List;

public record ModelEvaluationHistoryResponse(
    long total,
    int page,
    int size,
    List<ModelEvaluationReportDto> items
) {}

