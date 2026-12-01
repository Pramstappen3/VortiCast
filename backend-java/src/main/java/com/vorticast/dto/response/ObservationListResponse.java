package com.vorticast.dto.response;

import java.util.List;

public record ObservationListResponse(
    long total,
    Integer stormId,
    List<ObservationResponse> items
) {}

