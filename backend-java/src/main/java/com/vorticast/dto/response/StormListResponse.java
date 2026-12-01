package com.vorticast.dto.response;

import java.util.List;

public record StormListResponse(
    long total,
    List<StormResponse> items
) {}

