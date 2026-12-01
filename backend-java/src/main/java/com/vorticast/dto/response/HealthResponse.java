package com.vorticast.dto.response;

import java.util.Map;

public record HealthResponse(
    String status,
    String service,
    String version,
    String environment,
    Map<String, Object> database,
    Map<String, Object> mlService,
    String disclaimer
) {}

