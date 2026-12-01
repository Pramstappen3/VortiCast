package com.vorticast.dto.response;

import java.util.List;

public record PredictionHistoryResponse(
    Integer stormId,
    int total,
    List<PredictionResponseDto> items
) {}

